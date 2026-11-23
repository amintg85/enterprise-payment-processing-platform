package com.payplatform.payment.service;

import com.payplatform.core.error.PlatformException;
import com.payplatform.core.merchant.MerchantDirectory;
import com.payplatform.core.support.RetryExecutor;
import com.payplatform.ledger.domain.InsufficientFundsException;
import com.payplatform.ledger.service.AccountKey;
import com.payplatform.ledger.service.AccountQueryService;
import com.payplatform.payment.config.PaymentProperties;
import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.domain.PaymentAttempt;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import com.payplatform.payment.integration.PaymentProcessorGateway;
import com.payplatform.payment.integration.ProcessorResponse;
import com.payplatform.payment.integration.ProcessorUnavailableException;
import com.payplatform.payment.persistence.PaymentRepository;
import com.payplatform.payment.service.PaymentTransactions.AuthorizationOutcome;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Orchestrates the payment lifecycle. Deliberately not transactional itself: the external
 * authorization call happens between two short transactions so no database connection or row
 * lock is held while waiting on the processor.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentTransactions tx;
    private final PaymentRepository payments;
    private final PaymentProcessorGateway processor;
    private final RetryExecutor retryExecutor;
    private final MerchantDirectory merchants;
    private final AccountQueryService accountQueries;
    private final PaymentProperties properties;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public PaymentService(PaymentTransactions tx, PaymentRepository payments, PaymentProcessorGateway processor,
                          RetryExecutor processorRetryExecutor, MerchantDirectory merchants,
                          AccountQueryService accountQueries, PaymentProperties properties,
                          MeterRegistry meterRegistry, Clock clock) {
        this.tx = tx;
        this.payments = payments;
        this.processor = processor;
        this.retryExecutor = processorRetryExecutor;
        this.merchants = merchants;
        this.accountQueries = accountQueries;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    /**
     * Creates, authorizes and (for automatic capture) captures a payment.
     * Repeating a call with the same merchant and idempotency key returns the existing payment.
     */
    public Payment create(CreatePaymentCommand cmd) {
        validate(cmd);
        merchants.get(cmd.merchantId()).requireActive();

        if (cmd.idempotencyKey() != null) {
            var existing = payments.findByMerchantIdAndIdempotencyKey(cmd.merchantId(), cmd.idempotencyKey());
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        Payment payment;
        try {
            payment = tx.insert(cmd);
        } catch (DataIntegrityViolationException e) {
            // Concurrent request with the same idempotency key won the insert race.
            return payments.findByMerchantIdAndIdempotencyKey(cmd.merchantId(), cmd.idempotencyKey())
                    .orElseThrow(() -> e);
        }
        meterRegistry.counter("payments.created", "method", cmd.method().name()).increment();

        payment = authorize(payment);
        if (payment.getStatus() == PaymentStatus.AUTHORIZED && cmd.captureMode() == CaptureMode.AUTOMATIC) {
            payment = captureAutomatically(payment);
        }
        if (payment.getStatus() == PaymentStatus.FAILED) {
            meterRegistry.counter("payments.failed", "code", String.valueOf(payment.getFailureCode())).increment();
        }
        return payment;
    }

    public Payment capture(UUID paymentId, UUID merchantScope, Long amountMinor) {
        try {
            return tx.capture(paymentId, merchantScope, amountMinor);
        } catch (CaptureDeclinedException e) {
            tx.recordAttempt(paymentId, PaymentAttempt.Operation.CAPTURE, PaymentAttempt.Outcome.DECLINED,
                    e.declineCode(), e.getMessage());
            throw e;
        } catch (ProcessorUnavailableException e) {
            tx.recordAttempt(paymentId, PaymentAttempt.Operation.CAPTURE, PaymentAttempt.Outcome.ERROR,
                    "processor_unavailable", e.getMessage());
            throw e;
        }
    }

    public Payment voidPayment(UUID paymentId, UUID merchantScope) {
        return tx.voidPayment(paymentId, merchantScope);
    }

    private Payment authorize(Payment payment) {
        AuthorizationOutcome outcome = payment.getMethod() == PaymentMethod.WALLET
                ? authorizeWallet(payment)
                : authorizeCard(payment);
        return tx.applyAuthorization(payment.getId(), outcome);
    }

    /**
     * Wallet authorization is a non-locking balance pre-check that gives a fast decline. The
     * authoritative check happens when the capture journal is posted under row locks.
     */
    private AuthorizationOutcome authorizeWallet(Payment payment) {
        long balance = accountQueries.balanceOf(AccountKey.customerWallet(payment.getCustomerId(), payment.getCurrency()));
        List<PaymentAttempt> attempts = new ArrayList<>();
        if (balance < payment.getAmountMinor()) {
            attempts.add(attempt(payment, PaymentAttempt.Operation.AUTHORIZE, PaymentAttempt.Outcome.DECLINED, 1,
                    "INSUFFICIENT_FUNDS", "Wallet balance too low"));
            return new AuthorizationOutcome(null, "INSUFFICIENT_FUNDS", "Wallet balance too low", attempts);
        }
        attempts.add(attempt(payment, PaymentAttempt.Operation.AUTHORIZE, PaymentAttempt.Outcome.SUCCEEDED, 1, null, null));
        return new AuthorizationOutcome(ProcessorResponse.approved("wallet_" + payment.getId()), null, null, attempts);
    }

    private AuthorizationOutcome authorizeCard(Payment payment) {
        List<PaymentAttempt> attempts = new ArrayList<>();
        try {
            ProcessorResponse response = retryExecutor.execute(
                    () -> processor.authorize(payment.getId().toString(), payment.getPaymentToken(),
                            payment.getAmountMinor(), payment.getCurrency()),
                    (attemptNo, failure) -> {
                        log.info("Transient authorization failure for payment {} (attempt {}): {}",
                                payment.getId(), attemptNo, failure.getMessage());
                        attempts.add(attempt(payment, PaymentAttempt.Operation.AUTHORIZE, PaymentAttempt.Outcome.ERROR,
                                attemptNo, "processor_unavailable", failure.getMessage()));
                    });
            int attemptNo = attempts.size() + 1;
            if (response.approved()) {
                attempts.add(attempt(payment, PaymentAttempt.Operation.AUTHORIZE, PaymentAttempt.Outcome.SUCCEEDED,
                        attemptNo, null, null));
                return new AuthorizationOutcome(response, null, null, attempts);
            }
            attempts.add(attempt(payment, PaymentAttempt.Operation.AUTHORIZE, PaymentAttempt.Outcome.DECLINED,
                    attemptNo, response.declineCode(), response.message()));
            return new AuthorizationOutcome(response, response.declineCode().toUpperCase(), response.message(), attempts);
        } catch (ProcessorUnavailableException e) {
            attempts.add(attempt(payment, PaymentAttempt.Operation.AUTHORIZE, PaymentAttempt.Outcome.ERROR,
                    attempts.size() + 1, "processor_unavailable", e.getMessage()));
            return new AuthorizationOutcome(null, "PROCESSOR_UNAVAILABLE",
                    "Processor unavailable after " + retryExecutor.maxAttempts() + " attempts", attempts);
        }
    }

    private Payment captureAutomatically(Payment payment) {
        try {
            return tx.capture(payment.getId(), null, null);
        } catch (InsufficientFundsException e) {
            return tx.markFailed(payment.getId(), "INSUFFICIENT_FUNDS", e.getMessage(), PaymentAttempt.Operation.CAPTURE);
        } catch (CaptureDeclinedException e) {
            releaseAuthorization(payment);
            return tx.markFailed(payment.getId(), "CAPTURE_DECLINED", e.getMessage(), PaymentAttempt.Operation.CAPTURE);
        } catch (ProcessorUnavailableException e) {
            releaseAuthorization(payment);
            return tx.markFailed(payment.getId(), "PROCESSOR_UNAVAILABLE", e.getMessage(),
                    PaymentAttempt.Operation.CAPTURE);
        }
    }

    /**
     * A failed automatic capture must not leave the customer's card authorization (funds hold) open.
     * Best effort: a failure here is logged and recorded; the hold then expires at the issuer.
     */
    private void releaseAuthorization(Payment payment) {
        if (payment.getMethod() != PaymentMethod.CARD) {
            return;
        }
        try {
            ProcessorResponse response = retryExecutor.execute(() -> processor.voidAuthorization(
                    payment.getId() + ":void", payment.getProcessorReference(), payment.getPaymentToken()),
                    (attempt, failure) -> { });
            tx.recordAttempt(payment.getId(), PaymentAttempt.Operation.VOID,
                    response.approved() ? PaymentAttempt.Outcome.SUCCEEDED : PaymentAttempt.Outcome.DECLINED,
                    response.declineCode(), response.message());
        } catch (RuntimeException e) {
            log.warn("Could not void authorization of payment {} after failed capture: {}", payment.getId(),
                    e.getMessage());
            tx.recordAttempt(payment.getId(), PaymentAttempt.Operation.VOID, PaymentAttempt.Outcome.ERROR,
                    "void_failed", e.getMessage());
        }
    }

    private void validate(CreatePaymentCommand cmd) {
        if (!properties.getSupportedCurrencies().contains(cmd.currency())) {
            throw PlatformException.businessRule("UNSUPPORTED_CURRENCY", "Currency " + cmd.currency() + " is not supported");
        }
        if (cmd.amountMinor() <= 0 || cmd.amountMinor() > properties.getMaxAmountMinor()) {
            throw PlatformException.businessRule("INVALID_AMOUNT",
                    "Amount must be between 1 and " + properties.getMaxAmountMinor());
        }
        if (cmd.method() == PaymentMethod.CARD && (cmd.paymentToken() == null || cmd.paymentToken().isBlank())) {
            throw PlatformException.badRequest("PAYMENT_TOKEN_REQUIRED", "paymentToken is required for card payments");
        }
        if (cmd.method() == PaymentMethod.WALLET && cmd.captureMode() != CaptureMode.AUTOMATIC) {
            throw PlatformException.businessRule("UNSUPPORTED_CAPTURE_MODE", "Wallet payments must use AUTOMATIC capture");
        }
    }

    private PaymentAttempt attempt(Payment payment, PaymentAttempt.Operation op, PaymentAttempt.Outcome outcome,
                                   int attemptNo, String code, String message) {
        return new PaymentAttempt(payment.getId(), op, outcome, attemptNo, code, message, clock.instant());
    }
}
