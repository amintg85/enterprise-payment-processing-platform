package com.payplatform.notification.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Record of a customer-facing notification (e.g. a payment receipt) triggered by an event.
 */
@Entity
@Table(name = "notifications")
public class Notification extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "customer_id")
    private String customerId;

    @Column(nullable = false)
    private String channel;

    @Column(nullable = false)
    private String template;

    @Column(nullable = false)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Notification() {
    }

    public Notification(UUID eventId, UUID merchantId, String customerId, String channel, String template,
                        String status, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.merchantId = merchantId;
        this.customerId = customerId;
        this.channel = channel;
        this.template = template;
        this.status = status;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getTemplate() {
        return template;
    }

    public String getStatus() {
        return status;
    }
}
