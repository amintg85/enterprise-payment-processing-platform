package com.payplatform.core.merchant;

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
@Table(name = "merchants")
public class Merchant extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MerchantStatus status;

    @Column(name = "fee_bps", nullable = false)
    private int feeBps;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Merchant() {
    }

    public Merchant(String name, int feeBps, Instant now) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.status = MerchantStatus.ACTIVE;
        this.feeBps = validateFee(feeBps);
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(Integer newFeeBps, MerchantStatus newStatus, Instant now) {
        if (newFeeBps != null) {
            this.feeBps = validateFee(newFeeBps);
        }
        if (newStatus != null) {
            this.status = newStatus;
        }
        this.updatedAt = now;
    }

    private static int validateFee(int feeBps) {
        if (feeBps < 0 || feeBps > 10_000) {
            throw new IllegalArgumentException("feeBps must be between 0 and 10000");
        }
        return feeBps;
    }

    public MerchantSnapshot snapshot() {
        return new MerchantSnapshot(id, name, status, feeBps);
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public MerchantStatus getStatus() {
        return status;
    }

    public int getFeeBps() {
        return feeBps;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
