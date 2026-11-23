package com.payplatform.core.events;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Wire format of every event published to Kafka. {@code eventId} is globally unique and is the
 * key consumers use for de-duplication; {@code aggregateId} is the Kafka record key so that all
 * events of one aggregate land on the same partition in order.
 */
public record EventEnvelope(
        UUID eventId,
        String eventType,
        Instant occurredAt,
        UUID merchantId,
        String aggregateType,
        String aggregateId,
        Map<String, Object> data) {
}
