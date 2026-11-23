package com.payplatform.payment.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import com.payplatform.core.error.PlatformException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class Payment extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentMethod method;

    @Enumerated(EnumType.STRING)
    @Column(name = "capture_mode", nullable = false)
    private CaptureMode captureMode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(name = "payment_token")
    private String paymentToken;

    @Column(name = "captured_amount_minor", nullable = false)
    private long capturedAmountMinor;

    @Column(name = "refunded_amount_minor", nullable = false)
    private long refundedAmountMinor;

    @Column(name = "fee_minor", nullable = false)
    private long feeMinor;

    @Column(name = "processor_reference")
    private String processorReference;

    @Column(name = "failure_code")
    private String failureCode;

    @Column(name = "failure_message")
    private String failureMessage;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
    }

    public Payment(UUID merchantId, String customerId, UUID orderId, long amountMinor, String currency,
                   PaymentMethod method, CaptureMode captureMode, String paymentToken, String idempotencyKey,
                   Instant now) {
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("Payment amount must be positive");
        }
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.customerId = customerId;
        this.orderId = orderId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.method = method;
        this.captureMode = captureMode;
        this.paymentToken = paymentToken;
        this.idempotencyKey = idempotencyKey;
        this.status = PaymentStatus.CREATED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void markAuthorized(String processorReference, Instant now) {
        transitionTo(PaymentStatus.AUTHORIZED, now);
        this.processorReference = processorReference;
    }

    public void markFailed(String code, String message, Instant now) {
        transitionTo(PaymentStatus.FAILED, now);
        this.failureCode = code;
        this.failureMessage = message == null ? null : message.substring(0, Math.min(500, message.length()));
    }

    public void markCaptured(long captureAmountMinor, long feeMinor, Instant now) {
        if (captureAmountMinor <= 0 || captureAmountMinor > amountMinor) {
            throw PlatformException.businessRule("INVALID_CAPTURE_AMOUNT",
                    "Capture amount must be between 1 and the authorized amount " + amountMinor);
        }
        transitionTo(PaymentStatus.CAPTURED, now);
        this.capturedAmountMinor = captureAmountMinor;
        this.feeMinor = feeMinor;
    }

    public void markVoided(Instant now) {
        transitionTo(PaymentStatus.VOIDED, now);
    }

    public long refundableAmountMinor() {
        return status.isRefundable() ? capturedAmountMinor - refundedAmountMinor : 0;
    }

    public void applyRefund(long refundAmountMinor, Instant now) {
        if (!status.isRefundable()) {
            throw invalidState("refund");
        }
        if (refundAmountMinor <= 0 || refundAmountMinor > refundableAmountMinor()) {
            throw PlatformException.businessRule("REFUND_EXCEEDS_CAPTURED",
                    "Refund of " + refundAmountMinor + " exceeds refundable amount " + refundableAmountMinor());
        }
        this.refundedAmountMinor += refundAmountMinor;
        PaymentStatus next = refundedAmountMinor == capturedAmountMinor
                ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
        transitionTo(next, now);
    }

    private void transitionTo(PaymentStatus next, Instant now) {
        if (!status.canTransitionTo(next)) {
            throw invalidState(next.name().toLowerCase());
        }
        this.status = next;
        this.updatedAt = now;
    }

    private PlatformException invalidState(String operation) {
        return PlatformException.conflict("INVALID_PAYMENT_STATE",
                "Cannot " + operation + " payment " + id + " in status " + status);
    }

    public UUID getId() {
        return id;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public CaptureMode getCaptureMode() {
        return captureMode;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getPaymentToken() {
        return paymentToken;
    }

    public long getCapturedAmountMinor() {
        return capturedAmountMinor;
    }

    public long getRefundedAmountMinor() {
        return refundedAmountMinor;
    }

    public long getFeeMinor() {
        return feeMinor;
    }

    public String getProcessorReference() {
        return processorReference;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureMessage() {
        return failureMessage;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
