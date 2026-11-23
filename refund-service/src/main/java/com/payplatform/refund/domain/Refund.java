package com.payplatform.refund.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refunds")
public class Refund extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RefundStatus status;

    private String reason;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "processor_reference")
    private String processorReference;

    @Column(name = "failure_message")
    private String failureMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Refund() {
    }

    private Refund(UUID id, UUID paymentId, UUID merchantId, long amountMinor, String currency, RefundStatus status,
                   String reason, String idempotencyKey, String processorReference, String failureMessage,
                   Instant now) {
        this.id = id;
        this.paymentId = paymentId;
        this.merchantId = merchantId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = status;
        this.reason = reason;
        this.idempotencyKey = idempotencyKey;
        this.processorReference = processorReference;
        this.failureMessage = failureMessage;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public static Refund succeeded(UUID id, UUID paymentId, UUID merchantId, long amountMinor, String currency,
                                   String reason, String idempotencyKey, String processorReference, Instant now) {
        return new Refund(id, paymentId, merchantId, amountMinor, currency, RefundStatus.SUCCEEDED, reason,
                idempotencyKey, processorReference, null, now);
    }

    public static Refund failed(UUID id, UUID paymentId, UUID merchantId, long amountMinor, String currency,
                                String reason, String idempotencyKey, String failureMessage, Instant now) {
        return new Refund(id, paymentId, merchantId, amountMinor, currency, RefundStatus.FAILED, reason,
                idempotencyKey, null, failureMessage, now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getProcessorReference() {
        return processorReference;
    }

    public String getFailureMessage() {
        return failureMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
