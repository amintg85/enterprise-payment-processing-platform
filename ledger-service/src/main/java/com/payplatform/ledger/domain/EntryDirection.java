package com.payplatform.ledger.domain;

public enum EntryDirection {
    DEBIT,
    CREDIT;

    /** Signed effect of an entry of this direction on an account balance. */
    public long signedAmount(long amountMinor) {
        return this == CREDIT ? amountMinor : -amountMinor;
    }
}
