package com.payplatform.payment.domain;

public enum PaymentMethod {
    /** Card payment routed through the external processor gateway. */
    CARD,
    /** Payment from the customer's stored-value wallet held in the platform ledger. */
    WALLET
}
