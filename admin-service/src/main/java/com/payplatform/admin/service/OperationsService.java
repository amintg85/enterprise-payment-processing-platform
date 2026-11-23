package com.payplatform.admin.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Operational health indicators that are not covered by Actuator: async backlogs and stuck work.
 */
@Service
public class OperationsService {

    public record OpsSummary(long outboxBacklog, Long oldestUnpublishedEventAgeSeconds,
                             Map<String, Long> webhookDeliveriesByStatus, long deadLetterEvents,
                             long paymentsFailedLastHour, long checkoutsStuckOver15Minutes,
                             long idempotencyKeysInProgress, Instant generatedAt) {
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public OperationsService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OpsSummary summary() {
        Instant now = clock.instant();
        long backlog = count("SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL");
        Timestamp oldest = jdbc.queryForObject("SELECT MIN(created_at) FROM outbox_events WHERE published_at IS NULL",
                Timestamp.class);
        Map<String, Long> deliveries = new LinkedHashMap<>();
        jdbc.query("SELECT status, COUNT(*) FROM webhook_deliveries GROUP BY status ORDER BY status",
                rs -> {
                    deliveries.put(rs.getString(1), rs.getLong(2));
                });
        long deadLetters = count("SELECT COUNT(*) FROM dead_letter_events");
        long failed = count("SELECT COUNT(*) FROM payments WHERE status = 'FAILED' AND updated_at >= ?",
                Timestamp.from(now.minus(Duration.ofHours(1))));
        long stuck = count("SELECT COUNT(*) FROM orders WHERE status = 'CHECKOUT_IN_PROGRESS' AND updated_at < ?",
                Timestamp.from(now.minus(Duration.ofMinutes(15))));
        long inProgress = count("SELECT COUNT(*) FROM idempotency_records WHERE status = 'IN_PROGRESS'");
        return new OpsSummary(backlog,
                oldest == null ? null : Duration.between(oldest.toInstant(), now).toSeconds(),
                deliveries, deadLetters, failed, stuck, inProgress, now);
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }
}
