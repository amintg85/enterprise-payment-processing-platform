package com.payplatform.notification.service;

import com.payplatform.core.support.BackoffPolicy;
import com.payplatform.notification.config.WebhookProperties;
import com.payplatform.notification.domain.WebhookDelivery;
import com.payplatform.notification.domain.WebhookEndpoint;
import com.payplatform.notification.integration.WebhookClient;
import com.payplatform.notification.persistence.WebhookDeliveryRepository;
import com.payplatform.notification.persistence.WebhookEndpointRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Delivers due webhooks.
 *
 * <ol>
 *   <li>Claim: in a short transaction, select due rows with {@code FOR UPDATE SKIP LOCKED} and push
 *       their {@code next_attempt_at} forward by a lease, hiding them from other dispatchers.</li>
 *   <li>Send each over HTTP with no transaction or lock held.</li>
 *   <li>Record the outcome; failures are rescheduled with exponential backoff until the attempt
 *       budget is exhausted, then marked DEAD.</li>
 * </ol>
 * Delivery is at-least-once: receivers must de-duplicate on the event id header.
 */
@Component
@ConditionalOnProperty(name = "platform.webhooks.dispatcher-enabled", havingValue = "true", matchIfMissing = true)
public class WebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);

    private final NamedParameterJdbcTemplate jdbc;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookEndpointRepository endpoints;
    private final WebhookClient client;
    private final WebhookProperties properties;
    private final BackoffPolicy backoff;
    private final TransactionTemplate tx;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public WebhookDispatcher(NamedParameterJdbcTemplate jdbc, WebhookDeliveryRepository deliveries,
                             WebhookEndpointRepository endpoints, WebhookClient client, WebhookProperties properties,
                             PlatformTransactionManager txManager, MeterRegistry meterRegistry, Clock clock) {
        this.jdbc = jdbc;
        this.deliveries = deliveries;
        this.endpoints = endpoints;
        this.client = client;
        this.properties = properties;
        this.backoff = new BackoffPolicy(properties.getInitialBackoff(), properties.getBackoffMultiplier(),
                properties.getMaxBackoff(), 0.1);
        this.tx = new TransactionTemplate(txManager);
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${platform.webhooks.poll-interval-ms:1000}")
    public void dispatchDue() {
        List<UUID> claimed = tx.execute(status -> claimDue());
        if (claimed == null) {
            return;
        }
        for (UUID deliveryId : claimed) {
            try {
                deliver(deliveryId);
            } catch (RuntimeException e) {
                // Leave the row claimed; it becomes due again when the lease expires.
                log.error("Unexpected error delivering webhook {}", deliveryId, e);
            }
        }
    }

    List<UUID> claimDue() {
        Instant now = clock.instant();
        List<UUID> ids = jdbc.queryForList("""
                SELECT id FROM webhook_deliveries
                WHERE status IN ('PENDING', 'RETRYING') AND next_attempt_at <= :now
                ORDER BY next_attempt_at
                LIMIT :limit
                FOR UPDATE SKIP LOCKED
                """, new MapSqlParameterSource("now", Timestamp.from(now)).addValue("limit", properties.getBatchSize()),
                UUID.class);
        if (!ids.isEmpty()) {
            jdbc.update("UPDATE webhook_deliveries SET next_attempt_at = :leaseUntil WHERE id IN (:ids)",
                    new MapSqlParameterSource("leaseUntil", Timestamp.from(now.plus(properties.getClaimLease())))
                            .addValue("ids", ids));
        }
        return ids;
    }

    private void deliver(UUID deliveryId) {
        WebhookDelivery delivery = deliveries.findById(deliveryId).orElse(null);
        if (delivery == null) {
            return;
        }
        Optional<WebhookEndpoint> endpoint = endpoints.findById(delivery.getEndpointId()).filter(WebhookEndpoint::isActive);
        if (endpoint.isEmpty()) {
            record(deliveryId, d -> d.markDead("Endpoint disabled", clock.instant()));
            return;
        }
        WebhookClient.Result result = client.send(endpoint.get().getUrl(), endpoint.get().getSecret(), deliveryId,
                delivery.getEventId(), delivery.getPayload());
        Instant now = clock.instant();
        if (result.success()) {
            record(deliveryId, d -> d.recordSuccess(result.statusCode(), now));
            meterRegistry.counter("webhooks.delivered").increment();
            return;
        }
        int attemptsAfterThis = delivery.getAttemptCount() + 1;
        Instant next = attemptsAfterThis >= properties.getMaxAttempts() ? null : now.plus(backoff.delay(attemptsAfterThis));
        record(deliveryId, d -> d.recordFailure(result.statusCode(), result.error(), next, now));
        meterRegistry.counter(next == null ? "webhooks.dead" : "webhooks.retry_scheduled").increment();
        log.info("Webhook delivery {} attempt {} failed ({}); {}", deliveryId, attemptsAfterThis, result.error(),
                next == null ? "giving up" : "retrying at " + next);
    }

    private void record(UUID deliveryId, java.util.function.Consumer<WebhookDelivery> change) {
        tx.executeWithoutResult(status -> deliveries.findById(deliveryId).ifPresent(change));
    }
}
