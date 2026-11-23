package com.payplatform.core.events;

public final class EventTypes {

    public static final String PAYMENT_AUTHORIZED = "payment.authorized";
    public static final String PAYMENT_CAPTURED = "payment.captured";
    public static final String PAYMENT_FAILED = "payment.failed";
    public static final String PAYMENT_VOIDED = "payment.voided";
    public static final String REFUND_SUCCEEDED = "refund.succeeded";
    public static final String REFUND_FAILED = "refund.failed";
    public static final String ORDER_PAID = "order.paid";
    public static final String ORDER_PAYMENT_FAILED = "order.payment_failed";

    public static final java.util.Set<String> ALL = java.util.Set.of(PAYMENT_AUTHORIZED, PAYMENT_CAPTURED,
            PAYMENT_FAILED, PAYMENT_VOIDED, REFUND_SUCCEEDED, REFUND_FAILED, ORDER_PAID, ORDER_PAYMENT_FAILED);

    private EventTypes() {
    }
}
