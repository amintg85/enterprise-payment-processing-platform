package com.payplatform.ledger.service;

import com.payplatform.core.error.PlatformException;
import com.payplatform.ledger.domain.Account;
import com.payplatform.ledger.domain.JournalEntry;
import com.payplatform.ledger.domain.LedgerEntry;
import com.payplatform.ledger.persistence.AccountRepository;
import com.payplatform.ledger.persistence.JournalEntryRepository;
import com.payplatform.ledger.persistence.LedgerEntryRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Books balanced journals against ledger accounts.
 *
 * <p>Consistency guarantees:
 * <ul>
 *   <li>A journal and all of its entries commit atomically with the caller's transaction.</li>
 *   <li>Each (referenceType, referenceId) can be booked once (unique index on journal_entries).</li>
 *   <li>All accounts touched by a journal are row-locked in ascending id order before any balance
 *       is changed, preventing lost updates and lock-order deadlocks.</li>
 *   <li>Accounts that may not go negative reject the journal with {@code INSUFFICIENT_FUNDS}.</li>
 * </ul>
 */
@Service
public class LedgerService {

    private final AccountRepository accounts;
    private final JournalEntryRepository journals;
    private final LedgerEntryRepository entries;
    private final Clock clock;

    public LedgerService(AccountRepository accounts, JournalEntryRepository journals, LedgerEntryRepository entries,
                         Clock clock) {
        this.accounts = accounts;
        this.journals = journals;
        this.entries = entries;
        this.clock = clock;
    }

    @Transactional
    public JournalEntry post(JournalRequest request) {
        Instant now = clock.instant();
        if (journals.existsByReferenceTypeAndReferenceId(request.referenceType(), request.referenceId())) {
            throw alreadyPosted(request);
        }
        JournalEntry journal;
        try {
            journal = journals.saveAndFlush(new JournalEntry(request.referenceType(), request.referenceId(),
                    request.currency(), request.description(), now));
        } catch (DataIntegrityViolationException e) {
            // A concurrent transaction booked the same reference first.
            throw alreadyPosted(request);
        }

        Map<AccountKey, UUID> accountIds = new LinkedHashMap<>();
        for (Posting posting : request.postings()) {
            accountIds.computeIfAbsent(posting.account(), this::resolveOrCreate);
        }
        Map<UUID, Account> locked = accounts.lockAllOrdered(accountIds.values()).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));

        for (Posting posting : request.postings()) {
            Account account = locked.get(accountIds.get(posting.account()));
            long balanceAfter = account.apply(posting.direction(), posting.amountMinor(), now);
            entries.save(new LedgerEntry(journal.getId(), account.getId(), posting.direction(),
                    posting.amountMinor(), balanceAfter, now));
        }
        return journal;
    }

    public boolean isPosted(String referenceType, String referenceId) {
        return journals.existsByReferenceTypeAndReferenceId(referenceType, referenceId);
    }

    /**
     * Returns the account id for the key, creating the account if needed. Safe under concurrency:
     * {@code INSERT ... ON CONFLICT DO NOTHING} waits for a competing insert and then no-ops.
     */
    @Transactional
    public UUID resolveOrCreate(AccountKey key) {
        return accounts.findIdByKey(key.type(), key.ownerId(), key.currency()).orElseGet(() -> {
            accounts.insertIfAbsent(UUID.randomUUID(), key.type().name(), key.ownerId(), key.currency(), clock.instant());
            return accounts.findIdByKey(key.type(), key.ownerId(), key.currency())
                    .orElseThrow(() -> new IllegalStateException("Account creation failed for " + key));
        });
    }

    private static PlatformException alreadyPosted(JournalRequest request) {
        return PlatformException.conflict("JOURNAL_ALREADY_POSTED",
                "Journal " + request.referenceType() + "/" + request.referenceId() + " has already been posted");
    }
}
