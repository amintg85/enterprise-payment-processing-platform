package com.payplatform.ledger.service;

import com.payplatform.ledger.domain.EntryDirection;

public record Posting(AccountKey account, EntryDirection direction, long amountMinor) {

    public static Posting debit(AccountKey account, long amountMinor) {
        return new Posting(account, EntryDirection.DEBIT, amountMinor);
    }

    public static Posting credit(AccountKey account, long amountMinor) {
        return new Posting(account, EntryDirection.CREDIT, amountMinor);
    }
}
