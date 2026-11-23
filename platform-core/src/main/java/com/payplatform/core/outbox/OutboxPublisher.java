package com.payplatform.core.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Relays unpublished outbox rows to Kafka.
 *
 * <p>Rows are claimed with {@code FOR UPDATE SKIP LOCKED} so several application instances can
 * run the relay concurrently without publishing the same row twice in the common case. Delivery
 * is at-least-once: if the process dies after Kafka acknowledged a record but before the row was
 * marked published, the event is sent again. Consumers must therefore de-duplicate by eventId.
 *
 * <p>Within a batch, a send failure stops the batch so that later events of the same aggregate are
 * not published ahead of an earlier one.
 */
@Component
@ConditionalOnProperty(name = "platform.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int batchSize;
    private final Duration sendTimeout;

    public OutboxPublisher(JdbcTemplate jdbc,
                           KafkaTemplate<String, String> kafkaTemplate,
                           PlatformTransactionManager txManager,
                           Clock clock,
                           @Value("${platform.outbox.batch-size:100}") int batchSize,
                           @Value("${platform.outbox.send-timeout:PT5S}") Duration sendTimeout) {
        this.jdbc = jdbc;
        this.kafkaTemplate = kafkaTemplate;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.batchSize = batchSize;
        this.sendTimeout = sendTimeout;
    }

    @Scheduled(fixedDelayString = "${platform.outbox.poll-interval-ms:500}")
    public void relay() {
        int published;
        do {
            Integer result = tx.execute(status -> publishBatch());
            published = result == null ? 0 : result;
        } while (published == batchSize);
    }

    int publishBatch() {
        List<Row> rows = jdbc.query("""
                SELECT id, topic, aggregate_id, payload FROM outbox_events
                WHERE published_at IS NULL
                ORDER BY created_at, id
                LIMIT ?
                FOR UPDATE SKIP LOCKED
                """, (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4)),
                batchSize);
        int published = 0;
        for (Row row : rows) {
            try {
                kafkaTemplate.send(row.topic(), row.aggregateId(), row.payload())
                        .get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
                jdbc.update("UPDATE outbox_events SET published_at = ?, publish_attempts = publish_attempts + 1 WHERE id = ?",
                        Timestamp.from(clock.instant()), row.id());
                published++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                recordFailure(row, e);
                break;
            } catch (Exception e) {
                log.warn("Failed to publish outbox event {} to {}: {}", row.id(), row.topic(), e.getMessage());
                recordFailure(row, e);
                break;
            }
        }
        return published;
    }

    private void recordFailure(Row row, Exception e) {
        String message = String.valueOf(e.getMessage());
        jdbc.update("UPDATE outbox_events SET publish_attempts = publish_attempts + 1, last_error = ? WHERE id = ?",
                message.length() > 1000 ? message.substring(0, 1000) : message, row.id());
    }

    private record Row(UUID id, String topic, String aggregateId, String payload) {
    }
}
