package com.payplatform.ledger.service;

import com.payplatform.core.error.PlatformException;
import com.payplatform.ledger.domain.Account;
import com.payplatform.ledger.domain.AccountType;
import com.payplatform.ledger.domain.LedgerEntry;
import com.payplatform.ledger.persistence.AccountRepository;
import com.payplatform.ledger.persistence.LedgerEntryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class AccountQueryService {

    private final AccountRepository accounts;
    private final LedgerEntryRepository entries;

    public AccountQueryService(AccountRepository accounts, LedgerEntryRepository entries) {
        this.accounts = accounts;
        this.entries = entries;
    }

    public Account get(UUID accountId) {
        return accounts.findById(accountId).orElseThrow(() -> PlatformException.notFound("Account", accountId));
    }

    public Optional<Account> find(AccountKey key) {
        return accounts.findByTypeAndOwnerIdAndCurrency(key.type(), key.ownerId(), key.currency());
    }

    public long balanceOf(AccountKey key) {
        return find(key).map(Account::getBalanceMinor).orElse(0L);
    }

    public List<Account> accountsOf(AccountType type, String ownerId) {
        return accounts.findByTypeAndOwnerId(type, ownerId);
    }

    public Page<LedgerEntry> entries(UUID accountId, Pageable pageable) {
        return entries.findByAccountIdOrderByCreatedAtDescIdDesc(accountId, pageable);
    }
}
