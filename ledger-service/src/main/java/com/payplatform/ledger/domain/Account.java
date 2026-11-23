package com.payplatform.ledger.domain;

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
@Table(name = "ledger_accounts")
public class Account extends AssignedIdEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false)
    private AccountType type;

    @Column(name = "owner_id", nullable = false)
    private String ownerId;

    @Column(nullable = false)
    private String currency;

    @Column(name = "balance_minor", nullable = false)
    private long balanceMinor;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Account() {
    }

    /**
     * Applies a single posting. Callers must hold a row lock on this account.
     *
     * @return the balance after the posting
     */
    public long apply(EntryDirection direction, long amountMinor, Instant now) {
        long newBalance = Math.addExact(balanceMinor, direction.signedAmount(amountMinor));
        if (newBalance < 0 && !type.negativeBalanceAllowed()) {
            throw new InsufficientFundsException(id, balanceMinor, amountMinor);
        }
        this.balanceMinor = newBalance;
        this.updatedAt = now;
        return newBalance;
    }

    public UUID getId() {
        return id;
    }

    public AccountType getType() {
        return type;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public String getCurrency() {
        return currency;
    }

    public long getBalanceMinor() {
        return balanceMinor;
    }

    public long getVersion() {
        return version;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
