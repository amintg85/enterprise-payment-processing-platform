package com.payplatform.core.security;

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
@Table(name = "platform_users")
public class PlatformUser extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Column(name = "merchant_id")
    private UUID merchantId;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PlatformUser() {
    }

    public PlatformUser(String username, String passwordHash, Role role, UUID merchantId, Instant createdAt) {
        if (role == Role.MERCHANT && merchantId == null) {
            throw new IllegalArgumentException("Merchant users require a merchantId");
        }
        if (role == Role.ADMIN && merchantId != null) {
            throw new IllegalArgumentException("Admin users must not be bound to a merchant");
        }
        this.id = UUID.randomUUID();
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
        this.merchantId = merchantId;
        this.enabled = true;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Role getRole() {
        return role;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public boolean isEnabled() {
        return enabled;
    }
}
