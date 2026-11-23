package com.payplatform.ledger.service;

/**
 * Journal reference types. Together with a reference id they uniquely identify a journal.
 */
public final class ReferenceTypes {

    public static final String PAYMENT_CAPTURE = "PAYMENT_CAPTURE";
    public static final String REFUND = "REFUND";
    public static final String WALLET_TOP_UP = "WALLET_TOP_UP";

    private ReferenceTypes() {
    }
}
