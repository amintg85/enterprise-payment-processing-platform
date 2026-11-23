package com.payplatform.order.domain;

public enum OrderStatus {
    /** Items and coupon can be changed. */
    DRAFT,
    /** Stock and coupon are reserved and payment is in flight. */
    CHECKOUT_IN_PROGRESS,
    PAID,
    /** Payment failed; reservations were released. The order can be edited and checked out again. */
    PAYMENT_FAILED,
    CANCELLED;

    public boolean isEditable() {
        return this == DRAFT || this == PAYMENT_FAILED;
    }
}
