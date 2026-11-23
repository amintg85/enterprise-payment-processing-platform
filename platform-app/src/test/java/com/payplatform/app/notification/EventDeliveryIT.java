package com.payplatform.app.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.app.support.WebhookTestServer;
import com.payplatform.core.events.EventEnvelope;
import com.payplatform.core.events.PlatformTopics;
import com.payplatform.notification.api.WebhookController.RegisterEndpointRequest;
import com.payplatform.notification.api.WebhookController.RegisteredEndpointResponse;
import com.payplatform.notification.service.WebhookSigner;
import com.payplatform.payment.api.PaymentDtos.CreatePaymentRequest;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.PaymentMethod;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end asynchronous flow: state change -> outbox -> Kafka -> consumer -> webhook / notification,
 * including de-duplication and dead-letter handling.
 */
class EventDeliveryIT extends IntegrationTestBase {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Autowired
    private ObjectMapper objectMapper;

    private WebhookTestServer server;
    private MerchantCredentials merchant;

    @BeforeEach
    void setUp() throws Exception {
        server = new WebhookTestServer();
        merchant = fixtures.merchant(290);
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private RegisteredEndpointResponse register(List<String> eventTypes) {
        return as(merchant).postForObject("/api/v1/webhooks/endpoints",
                new RegisterEndpointRequest(null, server.url(), eventTypes), RegisteredEndpointResponse.class);
    }

    private PaymentResponse pay(String token) {
        return postIdempotent(as(merchant), "/api/v1/payments", new CreatePaymentRequest(null, fixtures.customer(), null,
                2_000, "USD", PaymentMethod.CARD, token, null), newKey(), PaymentResponse.class).getBody();
    }

    private UUID outboxEventId(UUID paymentId, String eventType) {
        return jdbc.queryForObject("SELECT id FROM outbox_events WHERE aggregate_id = ? AND event_type = ?",
                UUID.class, paymentId.toString(), eventType);
    }

    private boolean processed(UUID eventId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM processed_events WHERE event_id = ?", Integer.class, eventId) == 1;
    }

    @Test
    void capturedPaymentIsDeliveredAsSignedWebhookAndReceipt() throws Exception {
        RegisteredEndpointResponse endpoint = register(List.of("payment.captured"));
        PaymentResponse payment = pay("tok_visa");
        UUID eventId = outboxEventId(payment.id(), "payment.captured");

        await().atMost(TIMEOUT).until(() -> server.received().size() == 1);
        WebhookTestServer.Received request = server.received().get(0);

        long timestamp = Long.parseLong(request.header(WebhookSigner.TIMESTAMP_HEADER));
        assertThat(WebhookSigner.verify(endpoint.signingSecret(), timestamp, request.body(),
                request.header(WebhookSigner.SIGNATURE_HEADER))).isTrue();
        assertThat(request.header(WebhookSigner.EVENT_ID_HEADER)).isEqualTo(eventId.toString());
        EventEnvelope envelope = objectMapper.readValue(request.body(), EventEnvelope.class);
        assertThat(envelope.eventType()).isEqualTo("payment.captured");
        assertThat(envelope.data()).containsEntry("paymentId", payment.id().toString())
                .containsEntry("capturedAmountMinor", 2000);

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT status FROM webhook_deliveries WHERE event_id = ?", String.class, eventId)).isEqualTo("SUCCEEDED"));
        assertThat(jdbc.queryForObject("SELECT template FROM notifications WHERE event_id = ?", String.class, eventId))
                .isEqualTo("payment_receipt");
        assertThat(jdbc.queryForObject("SELECT published_at IS NOT NULL FROM outbox_events WHERE id = ?",
                Boolean.class, eventId)).isTrue();
    }

    @Test
    void onlySubscribedEventTypesAreDelivered() {
        register(List.of("payment.captured"));
        PaymentResponse declined = pay("tok_decline");
        UUID failedEvent = outboxEventId(declined.id(), "payment.failed");

        await().atMost(TIMEOUT).until(() -> processed(failedEvent));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM webhook_deliveries WHERE event_id = ?", Integer.class,
                failedEvent)).isZero();
        assertThat(server.received()).isEmpty();
    }

    @Test
    void redeliveredKafkaEventsProduceExactlyOneWebhook() throws Exception {
        register(List.of());
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), "payment.captured", Instant.now(), merchant.id(),
                "PAYMENT", UUID.randomUUID().toString(), Map.of("customerId", "cus_dup", "amountMinor", 1));
        String json = objectMapper.writeValueAsString(envelope);

        for (int i = 0; i < 3; i++) {
            kafka.send(PlatformTopics.PAYMENTS, envelope.aggregateId(), json).get();
        }

        await().atMost(TIMEOUT).until(() -> processed(envelope.eventId()) && server.received().size() == 1);
        // Give the consumer time to process the two duplicates before asserting nothing else arrived.
        await().pollDelay(Duration.ofSeconds(2)).atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(server.received()).hasSize(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM webhook_deliveries WHERE event_id = ?",
                    Integer.class, envelope.eventId())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_id = ?",
                    Integer.class, envelope.eventId())).isEqualTo(1);
        });
    }

    @Test
    void malformedAndIncompleteEventsAreDeadLettered() throws Exception {
        String malformedKey = "malformed-" + UUID.randomUUID();
        String incompleteKey = "incomplete-" + UUID.randomUUID();
        kafka.send(PlatformTopics.PAYMENTS, malformedKey, "{not json").get();
        kafka.send(PlatformTopics.REFUNDS, incompleteKey, "{\"eventType\":\"refund.succeeded\"}").get();

        await().atMost(TIMEOUT).ignoreExceptions().untilAsserted(() -> {
            assertThat(jdbc.queryForObject("SELECT source_topic FROM dead_letter_events WHERE message_key = ?",
                    String.class, malformedKey)).isEqualTo(PlatformTopics.PAYMENTS);
            assertThat(jdbc.queryForObject("SELECT error_message FROM dead_letter_events WHERE message_key = ?",
                    String.class, incompleteKey)).contains("InvalidEventException");
        });
        Map<?, ?> deadLetters = asAdmin().getForObject("/api/v1/admin/ops/dead-letters?size=200", Map.class);
        assertThat((List<?>) deadLetters.get("items")).isNotEmpty();
    }
}
