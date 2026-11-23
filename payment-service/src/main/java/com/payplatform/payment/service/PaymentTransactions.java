package com.payplatform.payment.service;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.events.EventTypes;
import com.payplatform.core.merchant.MerchantDirectory;
import com.payplatform.core.money.MoneyMath;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.core.support.RetryExecutor;
import com.payplatform.ledger.service.AccountKey;
import com.payplatform.ledger.service.JournalRequest;
import com.payplatform.ledger.service.LedgerService;
import com.payplatform.ledger.service.Posting;
import com.payplatform.ledger.service.ReferenceTypes;
import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.domain.PaymentAttempt;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import com.payplatform.payment.integration.PaymentProcessorGateway;
import com.payplatform.payment.integration.ProcessorResponse;
import com.payplatform.payment.persistence.PaymentAttemptRepository;
import com.payplatform.payment.persistence.PaymentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional building blocks of the payment flow. Kept in a separate bean from
 * {@link PaymentService} so that each step runs through the transactional proxy.
 */
@Component
public class PaymentTransactions {

    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final PaymentProcessorGateway processor;
    private final RetryExecutor retryExecutor;
    private final LedgerService ledger;
    private final MerchantDirectory merchants;
    private final PaymentEvents events;
    private final AuditService audit;
    private final Clock clock;

    public PaymentTransactions(PaymentRepository payments, PaymentAttemptRepository attempts,
                               PaymentProcessorGateway processor, RetryExecutor processorRetryExecutor,
                               LedgerService ledger, MerchantDirectory merchants, PaymentEvents events,
                               AuditService audit, Clock clock) {
        this.payments = payments;
        this.attempts = attempts;
        this.processor = processor;
        this.retryExecutor = processorRetryExecutor;
        this.ledger = ledger;
        this.merchants = merchants;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public Payment insert(CreatePaymentCommand cmd) {
        Payment payment = payments.saveAndFlush(new Payment(cmd.merchantId(), cmd.customerId(), cmd.orderId(),
                cmd.amountMinor(), cmd.currency(), cmd.method(), cmd.captureMode(), cmd.paymentToken(),
                cmd.idempotencyKey(), clock.instant()));
        audit.record("PAYMENT_CREATED", "PAYMENT", payment.getId(), payment.getMerchantId(),
                Map.of("amountMinor", cmd.amountMinor(), "currency", cmd.currency(), "method", cmd.method()));
        return payment;
    }

    /**
     * Persists the outcome of an authorization performed outside of any transaction.
     */
    @Transactional
    public Payment applyAuthorization(UUID paymentId, AuthorizationOutcome outcome) {
        Payment payment = lock(paymentId);
        Instant now = clock.instant();
        outcome.attempts().forEach(attempts::save);
        if (outcome.response() != null && outcome.response().approved()) {
            payment.markAuthorized(outcome.response().processorReference(), now);
            events.publish(EventTypes.PAYMENT_AUTHORIZED, payment);
        } else {
            payment.markFailed(outcome.failureCode(), outcome.failureMessage(), now);
            events.publish(EventTypes.PAYMENT_FAILED, payment);
        }
        return payment;
    }

    /**
     * Captures an authorized payment and books it in the ledger in one transaction.
     *
     * <p>Known trade-off: the processor capture call (including retries) runs while the payment
     * row lock and a database connection are held. With a real network processor this limits
     * throughput and is a candidate for redesign (see engineering-tasks).
     */
    @Transactional
    public Payment capture(UUID paymentId, UUID merchantScope, Long requestedAmount) {
        Payment payment = lock(paymentId);
        CurrentActor.checkOwnership(merchantScope, payment.getMerchantId(), "Payment", paymentId);
        if (payment.getStatus() != PaymentStatus.AUTHORIZED) {
            throw PlatformException.conflict("INVALID_PAYMENT_STATE",
                    "Cannot capture payment " + paymentId + " in status " + payment.getStatus());
        }
        long amount = requestedAmount == null ? payment.getAmountMinor() : requestedAmount;
        if (amount <= 0 || amount > payment.getAmountMinor()) {
            throw PlatformException.businessRule("INVALID_CAPTURE_AMOUNT",
                    "Capture amount must be between 1 and " + payment.getAmountMinor());
        }
        Instant now = clock.instant();

        if (payment.getMethod() == PaymentMethod.CARD) {
            ProcessorResponse response = retryExecutor.execute(
                    () -> processor.capture(paymentId + ":capture", payment.getProcessorReference(),
                            payment.getPaymentToken(), amount, payment.getCurrency()),
                    (attempt, failure) -> { });
            if (!response.approved()) {
                throw new CaptureDeclinedException(response.declineCode(), response.message());
            }
        }

        int feeBps = merchants.get(payment.getMerchantId()).feeBps();
        long fee = MoneyMath.basisPoints(amount, feeBps);
        ledger.post(captureJournal(payment, amount, fee));
        payment.markCaptured(amount, fee, now);
        attempts.save(new PaymentAttempt(paymentId, PaymentAttempt.Operation.CAPTURE,
                PaymentAttempt.Outcome.SUCCEEDED, 1, null, null, now));
        events.publish(EventTypes.PAYMENT_CAPTURED, payment);
        audit.record("PAYMENT_CAPTURED", "PAYMENT", paymentId, payment.getMerchantId(),
                Map.of("amountMinor", amount, "feeMinor", fee));
        return payment;
    }

    @Transactional
    public Payment voidPayment(UUID paymentId, UUID merchantScope) {
        Payment payment = lock(paymentId);
        CurrentActor.checkOwnership(merchantScope, payment.getMerchantId(), "Payment", paymentId);
        if (payment.getStatus() != PaymentStatus.AUTHORIZED) {
            throw PlatformException.conflict("INVALID_PAYMENT_STATE",
                    "Cannot void payment " + paymentId + " in status " + payment.getStatus());
        }
        if (payment.getMethod() == PaymentMethod.CARD) {
            ProcessorResponse response = retryExecutor.execute(() -> processor.voidAuthorization(paymentId + ":void",
                    payment.getProcessorReference(), payment.getPaymentToken()), (attempt, failure) -> { });
            if (!response.approved()) {
                throw PlatformException.businessRule("VOID_DECLINED", "Void declined: " + response.message());
            }
        }
        Instant now = clock.instant();
        payment.markVoided(now);
        attempts.save(new PaymentAttempt(paymentId, PaymentAttempt.Operation.VOID, PaymentAttempt.Outcome.SUCCEEDED,
                1, null, null, now));
        events.publish(EventTypes.PAYMENT_VOIDED, payment);
        audit.record("PAYMENT_VOIDED", "PAYMENT", paymentId, payment.getMerchantId(), Map.of());
        return payment;
    }

    @Transactional
    public Payment markFailed(UUID paymentId, String code, String message, PaymentAttempt.Operation operation) {
        Payment payment = lock(paymentId);
        Instant now = clock.instant();
        payment.markFailed(code, message, now);
        attempts.save(new PaymentAttempt(paymentId, operation, PaymentAttempt.Outcome.DECLINED, 1, code, message, now));
        events.publish(EventTypes.PAYMENT_FAILED, payment);
        return payment;
    }

    @Transactional
    public void recordAttempt(UUID paymentId, PaymentAttempt.Operation operation, PaymentAttempt.Outcome outcome,
                              String code, String message) {
        attempts.save(new PaymentAttempt(paymentId, operation, outcome, 1, code, message, clock.instant()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Payment lock(UUID paymentId) {
        return payments.findByIdForUpdate(paymentId).orElseThrow(() -> PlatformException.notFound("Payment", paymentId));
    }

    private static JournalRequest captureJournal(Payment payment, long amount, long fee) {
        String currency = payment.getCurrency();
        AccountKey source = payment.getMethod() == PaymentMethod.WALLET
                ? AccountKey.customerWallet(payment.getCustomerId(), currency)
                : AccountKey.clearing(currency);
        List<Posting> postings = new ArrayList<>();
        postings.add(Posting.debit(source, amount));
        postings.add(Posting.credit(AccountKey.merchant(payment.getMerchantId(), currency), amount - fee));
        if (fee > 0) {
            postings.add(Posting.credit(AccountKey.fees(currency), fee));
        }
        return new JournalRequest(ReferenceTypes.PAYMENT_CAPTURE, payment.getId().toString(), currency,
                "Capture of payment " + payment.getId(), postings);
    }

    /**
     * Result of an authorization performed outside a transaction, including every attempt made.
     */
    public record AuthorizationOutcome(ProcessorResponse response, String failureCode, String failureMessage,
                                       List<PaymentAttempt> attempts) {
    }
}
