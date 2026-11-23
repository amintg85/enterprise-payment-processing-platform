package com.payplatform.ledger.domain;

/**
 * Ledger account categories. Balances follow one convention for every account:
 * {@code balance = sum(credits) - sum(debits)}. As a result the balances of all accounts in a
 * currency always sum to zero, which reconciliation verifies.
 */
public enum AccountType {
    /** Stored-value balance of an end customer; may never go negative. */
    CUSTOMER_WALLET(false),
    /** Amount the platform owes a merchant; can go negative after refunds. */
    MERCHANT(true),
    /** Funds in transit with the card networks; debited on card capture. */
    PLATFORM_CLEARING(true),
    /** Processing fees earned by the platform. */
    PLATFORM_FEES(true);

    private final boolean negativeBalanceAllowed;

    AccountType(boolean negativeBalanceAllowed) {
        this.negativeBalanceAllowed = negativeBalanceAllowed;
    }

    public boolean negativeBalanceAllowed() {
        return negativeBalanceAllowed;
    }
}
