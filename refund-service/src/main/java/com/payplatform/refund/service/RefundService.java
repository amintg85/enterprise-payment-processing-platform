package com.payplatform.refund.service;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.events.EventTypes;
import com.payplatform.core.events.PlatformTopics;
import com.payplatform.core.outbox.OutboxWriter;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.core.support.RetryExecutor;
import com.payplatform.ledger.service.AccountKey;
import com.payplatform.ledger.service.JournalRequest;
import com.payplatform.ledger.service.LedgerService;
import com.payplatform.ledger.service.Posting;
import com.payplatform.ledger.service.ReferenceTypes;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.integration.PaymentProcessorGateway;
import com.payplatform.payment.integration.ProcessorResponse;
import com.payplatform.payment.service.PaymentRefundSupport;
import com.payplatform.payment.service.PaymentSnapshot;
import com.payplatform.refund.domain.Refund;
import com.payplatform.refund.persistence.RefundRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Full and partial refunds.
 *
 * <p>Correctness under concurrency relies on the payment row lock taken by
 * {@link PaymentRefundSupport#lockForRefund}: all refunds of one payment are serialized, so the
 * refundable amount read after acquiring the lock is authoritative. Duplicate requests (same
 * merchant and idempotency key) are detected after the lock is held, which closes the window
 * where two identical requests could both pass a pre-check.
 */
@Service
public class RefundService {

    public record RefundCommand(UUID paymentId, UUID merchantScope, Long amountMinor, String reason,
                                String idempotencyKey) {
    }

    private final RefundRepository refunds;
    private final PaymentRefundSupport payments;
    private final PaymentProcessorGateway processor;
    private final RetryExecutor retryExecutor;
    private final LedgerService ledger;
    private final OutboxWriter outbox;
    private final AuditService audit;
    private final Clock clock;

    public RefundService(RefundRepository refunds, PaymentRefundSupport payments, PaymentProcessorGateway processor,
                         RetryExecutor processorRetryExecutor, LedgerService ledger, OutboxWriter outbox,
                         AuditService audit, Clock clock) {
        this.refunds = refunds;
        this.payments = payments;
        this.processor = processor;
        this.retryExecutor = processorRetryExecutor;
        this.ledger = ledger;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public Refund refund(RefundCommand cmd) {
        PaymentSnapshot payment = payments.lockForRefund(cmd.paymentId(), cmd.merchantScope());

        if (cmd.idempotencyKey() != null) {
            Optional<Refund> duplicate = refunds.findByMerchantIdAndIdempotencyKey(payment.merchantId(), cmd.idempotencyKey());
            if (duplicate.isPresent()) {
                if (!duplicate.get().getPaymentId().equals(cmd.paymentId())) {
                    throw PlatformException.businessRule("IDEMPOTENCY_KEY_REUSED",
                            "Idempotency-Key was already used for a refund of another payment");
                }
                return duplicate.get();
            }
        }

        if (!payment.status().isRefundable()) {
            throw PlatformException.conflict("PAYMENT_NOT_REFUNDABLE",
                    "Payment " + payment.id() + " in status " + payment.status() + " cannot be refunded");
        }
        long refundable = payment.refundableAmountMinor();
        long amount = cmd.amountMinor() == null ? refundable : cmd.amountMinor();
        if (amount <= 0 || amount > refundable) {
            throw PlatformException.businessRule("REFUND_EXCEEDS_CAPTURED",
                    "Refund of " + amount + " exceeds refundable amount " + refundable);
        }

        UUID refundId = UUID.randomUUID();
        Instant now = clock.instant();
        String processorReference = null;
        if (payment.method() == PaymentMethod.CARD) {
            ProcessorResponse response = retryExecutor.execute(() -> processor.refund(refundId.toString(),
                    payment.processorReference(), payment.paymentToken(), amount, payment.currency()),
                    (attempt, failure) -> { });
            if (!response.approved()) {
                Refund failed = refunds.save(Refund.failed(refundId, payment.id(), payment.merchantId(), amount,
                        payment.currency(), cmd.reason(), cmd.idempotencyKey(), response.message(), now));
                publish(EventTypes.REFUND_FAILED, failed, payment);
                return failed;
            }
            processorReference = response.processorReference();
        }

        ledger.post(refundJournal(refundId, payment, amount));
        payments.recordRefund(payment.id(), amount);
        Refund refund = refunds.save(Refund.succeeded(refundId, payment.id(), payment.merchantId(), amount,
                payment.currency(), cmd.reason(), cmd.idempotencyKey(), processorReference, now));
        publish(EventTypes.REFUND_SUCCEEDED, refund, payment);
        audit.record("REFUND_CREATED", "REFUND", refundId, payment.merchantId(),
                Map.of("paymentId", payment.id(), "amountMinor", amount));
        return refund;
    }

    @Transactional(readOnly = true)
    public List<Refund> forPayment(UUID paymentId, UUID merchantScope) {
        List<Refund> result = refunds.findByPaymentIdOrderByCreatedAtAsc(paymentId);
        result.stream().findFirst().ifPresent(r ->
                CurrentActor.checkOwnership(merchantScope, r.getMerchantId(), "Payment", paymentId));
        return result;
    }

    @Transactional(readOnly = true)
    public Refund get(UUID refundId, UUID merchantScope) {
        Refund refund = refunds.findById(refundId).orElseThrow(() -> PlatformException.notFound("Refund", refundId));
        CurrentActor.checkOwnership(merchantScope, refund.getMerchantId(), "Refund", refundId);
        return refund;
    }

    /**
     * The merchant bears the refund in full; processing fees are not returned.
     */
    private static JournalRequest refundJournal(UUID refundId, PaymentSnapshot payment, long amount) {
        String currency = payment.currency();
        AccountKey destination = payment.method() == PaymentMethod.WALLET
                ? AccountKey.customerWallet(payment.customerId(), currency)
                : AccountKey.clearing(currency);
        return new JournalRequest(ReferenceTypes.REFUND, refundId.toString(), currency,
                "Refund " + refundId + " of payment " + payment.id(), List.of(
                Posting.debit(AccountKey.merchant(payment.merchantId(), currency), amount),
                Posting.credit(destination, amount)));
    }

    private void publish(String eventType, Refund refund, PaymentSnapshot payment) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("refundId", refund.getId());
        data.put("paymentId", refund.getPaymentId());
        data.put("customerId", payment.customerId());
        data.put("amountMinor", refund.getAmountMinor());
        data.put("currency", refund.getCurrency());
        data.put("status", refund.getStatus());
        data.put("reason", refund.getReason());
        outbox.append(PlatformTopics.REFUNDS, "PAYMENT", payment.id().toString(), eventType, refund.getMerchantId(), data);
    }
}
