package com.payplatform.order.domain;

public enum CouponType {
    /** {@code value} is in basis points of the subtotal (1500 = 15%). */
    PERCENT,
    /** {@code value} is a fixed amount in minor units of the coupon's currency. */
    FIXED_AMOUNT
}
