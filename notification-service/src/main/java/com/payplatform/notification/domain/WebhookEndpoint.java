package com.payplatform.notification.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "webhook_endpoints")
public class WebhookEndpoint extends AssignedIdEntity {

    public static final String ALL_EVENTS = "*";

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(nullable = false)
    private String url;

    /**
     * HMAC signing secret. Stored in plaintext because it is needed to sign every delivery;
     * encrypting it at rest is an open engineering task.
     */
    @Column(nullable = false)
    private String secret;

    /** Comma-separated event types, or {@code *} for all. */
    @Column(name = "event_types", nullable = false)
    private String eventTypes;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WebhookEndpoint() {
    }

    public WebhookEndpoint(UUID merchantId, String url, String secret, List<String> eventTypes, Instant now) {
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.url = url;
        this.secret = secret;
        this.eventTypes = eventTypes == null || eventTypes.isEmpty() ? ALL_EVENTS : String.join(",", eventTypes);
        this.active = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean subscribesTo(String eventType) {
        return ALL_EVENTS.equals(eventTypes) || eventTypeList().contains(eventType);
    }

    public List<String> eventTypeList() {
        return Arrays.stream(eventTypes.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    public void deactivate(Instant now) {
        this.active = false;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public String getUrl() {
        return url;
    }

    public String getSecret() {
        return secret;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
