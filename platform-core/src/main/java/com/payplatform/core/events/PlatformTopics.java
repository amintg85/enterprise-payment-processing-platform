package com.payplatform.core.events;

import java.util.List;

/**
 * Kafka topic names shared by producers (via the outbox) and consumers.
 */
public final class PlatformTopics {

    public static final String PAYMENTS = "payments.events";
    public static final String REFUNDS = "refunds.events";
    public static final String ORDERS = "orders.events";
    public static final String DLT_SUFFIX = ".DLT";

    public static final List<String> ALL = List.of(PAYMENTS, REFUNDS, ORDERS);

    private PlatformTopics() {
    }

    public static String deadLetterTopic(String topic) {
        return topic + DLT_SUFFIX;
    }
}
