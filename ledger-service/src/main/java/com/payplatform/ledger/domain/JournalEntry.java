package com.payplatform.ledger.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A balanced group of ledger entries describing one business event. The pair
 * ({@code referenceType}, {@code referenceId}) is unique, which makes posting idempotent at the
 * database level: the same capture or refund can never be booked twice.
 */
@Entity
@Table(name = "journal_entries")
public class JournalEntry extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "reference_type", nullable = false)
    private String referenceType;

    @Column(name = "reference_id", nullable = false)
    private String referenceId;

    @Column(nullable = false)
    private String currency;

    private String description;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected JournalEntry() {
    }

    public JournalEntry(String referenceType, String referenceId, String currency, String description, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.currency = currency;
        this.description = description;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public String getReferenceType() {
        return referenceType;
    }

    public String getReferenceId() {
        return referenceId;
    }

    public String getCurrency() {
        return currency;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
