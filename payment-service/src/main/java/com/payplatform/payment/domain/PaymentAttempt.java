package com.payplatform.payment.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One call to the processor (or the wallet ledger) on behalf of a payment, kept for diagnostics.
 */
@Entity
@Table(name = "payment_attempts")
public class PaymentAttempt extends AssignedIdEntity {

    public enum Operation { AUTHORIZE, CAPTURE, VOID }

    public enum Outcome { SUCCEEDED, DECLINED, ERROR }

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Operation operation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Outcome outcome;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Column(name = "error_code")
    private String errorCode;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PaymentAttempt() {
    }

    public PaymentAttempt(UUID paymentId, Operation operation, Outcome outcome, int attemptNumber, String errorCode,
                          String errorMessage, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.paymentId = paymentId;
        this.operation = operation;
        this.outcome = outcome;
        this.attemptNumber = attemptNumber;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage == null ? null : errorMessage.substring(0, Math.min(500, errorMessage.length()));
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public Operation getOperation() {
        return operation;
    }

    public Outcome getOutcome() {
        return outcome;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
