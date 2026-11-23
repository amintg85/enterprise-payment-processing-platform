package com.payplatform.notification.domain;

import com.payplatform.core.error.PlatformException;
import com.payplatform.core.persistence.AssignedIdEntity;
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
@Table(name = "webhook_deliveries")
public class WebhookDelivery extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DeliveryStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_status_code")
    private Integer lastStatusCode;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WebhookDelivery() {
    }

    public WebhookDelivery(UUID endpointId, UUID merchantId, UUID eventId, String eventType, String payload, Instant now) {
        this.id = UUID.randomUUID();
        this.endpointId = endpointId;
        this.merchantId = merchantId;
        this.eventId = eventId;
        this.eventType = eventType;
        this.payload = payload;
        this.status = DeliveryStatus.PENDING;
        this.nextAttemptAt = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean isDue(Instant now) {
        return (status == DeliveryStatus.PENDING || status == DeliveryStatus.RETRYING) && !nextAttemptAt.isAfter(now);
    }

    public void recordSuccess(int statusCode, Instant now) {
        this.attemptCount++;
        this.status = DeliveryStatus.SUCCEEDED;
        this.lastStatusCode = statusCode;
        this.lastError = null;
        this.deliveredAt = now;
        this.updatedAt = now;
    }

    /**
     * @param nextAttempt when to retry, or {@code null} to give up (DEAD)
     */
    public void recordFailure(Integer statusCode, String error, Instant nextAttempt, Instant now) {
        this.attemptCount++;
        this.lastStatusCode = statusCode;
        this.lastError = error == null ? null : error.substring(0, Math.min(1000, error.length()));
        if (nextAttempt == null) {
            this.status = DeliveryStatus.DEAD;
        } else {
            this.status = DeliveryStatus.RETRYING;
            this.nextAttemptAt = nextAttempt;
        }
        this.updatedAt = now;
    }

    public void markDead(String reason, Instant now) {
        this.status = DeliveryStatus.DEAD;
        this.lastError = reason;
        this.updatedAt = now;
    }

    /** Manual redelivery of a dead delivery: resets the attempt budget. */
    public void scheduleManualRetry(Instant now) {
        if (status != DeliveryStatus.DEAD) {
            throw PlatformException.conflict("DELIVERY_NOT_DEAD", "Only DEAD deliveries can be retried manually");
        }
        this.status = DeliveryStatus.RETRYING;
        this.attemptCount = 0;
        this.nextAttemptAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getEndpointId() {
        return endpointId;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public DeliveryStatus getStatus() {
        return status;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Integer getLastStatusCode() {
        return lastStatusCode;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
