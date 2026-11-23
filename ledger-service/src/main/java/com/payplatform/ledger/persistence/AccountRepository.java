package com.payplatform.ledger.persistence;

import com.payplatform.ledger.domain.Account;
import com.payplatform.ledger.domain.AccountType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByTypeAndOwnerIdAndCurrency(AccountType type, String ownerId, String currency);

    List<Account> findByTypeAndOwnerId(AccountType type, String ownerId);

    /**
     * Resolves only the id. Loading the entity here would put an unlocked snapshot into the
     * persistence context, and a later locking query would return that stale instance.
     */
    @Query("select a.id from Account a where a.type = :type and a.ownerId = :ownerId and a.currency = :currency")
    Optional<UUID> findIdByKey(@Param("type") AccountType type, @Param("ownerId") String ownerId,
                               @Param("currency") String currency);

    /**
     * Locks the given accounts in ascending id order. A consistent lock order across all
     * transactions prevents deadlocks when two journals touch the same accounts.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id in :ids order by a.id")
    List<Account> lockAllOrdered(@Param("ids") Collection<UUID> ids);

    /**
     * Race-free "create if absent": concurrent callers creating the same account both succeed and
     * end up referencing a single row.
     */
    @Modifying
    @Query(value = """
            INSERT INTO ledger_accounts (id, account_type, owner_id, currency, balance_minor, version, created_at, updated_at)
            VALUES (:id, :type, :ownerId, :currency, 0, 0, :now, :now)
            ON CONFLICT (account_type, owner_id, currency) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("type") String type, @Param("ownerId") String ownerId,
                       @Param("currency") String currency, @Param("now") Instant now);
}
