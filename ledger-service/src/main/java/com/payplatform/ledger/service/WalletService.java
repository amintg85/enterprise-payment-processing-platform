package com.payplatform.ledger.service;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.money.Money;
import com.payplatform.ledger.domain.JournalEntry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Customer stored-value wallets. A top-up moves funds from clearing into the wallet.
 */
@Service
public class WalletService {

    private final LedgerService ledger;
    private final AccountQueryService accountQueries;
    private final AuditService audit;

    public WalletService(LedgerService ledger, AccountQueryService accountQueries, AuditService audit) {
        this.ledger = ledger;
        this.accountQueries = accountQueries;
        this.audit = audit;
    }

    @Transactional
    public long topUp(String customerId, Money amount, String reference) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("Top-up amount must be positive");
        }
        AccountKey wallet = AccountKey.customerWallet(customerId, amount.currency());
        JournalEntry journal = ledger.post(new JournalRequest(ReferenceTypes.WALLET_TOP_UP, reference, amount.currency(),
                "Wallet top-up for " + customerId, List.of(
                Posting.debit(AccountKey.clearing(amount.currency()), amount.amountMinor()),
                Posting.credit(wallet, amount.amountMinor()))));
        audit.record("WALLET_TOPPED_UP", "WALLET", customerId, null,
                Map.of("amountMinor", amount.amountMinor(), "currency", amount.currency(), "journalId", journal.getId()));
        return accountQueries.balanceOf(wallet);
    }
}
