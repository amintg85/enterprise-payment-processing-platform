package com.payplatform.notification.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Consumer-side de-duplication ledger. Inserting the (consumer, eventId) marker in the same
 * transaction as the event's side effects gives effectively-once processing on top of Kafka's
 * at-least-once delivery.
 */
@Repository
public class ProcessedEventStore {

    private final JdbcTemplate jdbc;

    public ProcessedEventStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @return {@code true} if this is the first time the consumer sees the event
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean markProcessed(String consumer, UUID eventId, Instant now) {
        return jdbc.update("""
                INSERT INTO processed_events (consumer_name, event_id, processed_at) VALUES (?, ?, ?)
                ON CONFLICT (consumer_name, event_id) DO NOTHING
                """, consumer, eventId, Timestamp.from(now)) == 1;
    }
}