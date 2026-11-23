package com.payplatform.app.notification;

import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.app.support.WebhookTestServer;
import com.payplatform.notification.api.WebhookController.RegisterEndpointRequest;
import com.payplatform.notification.api.WebhookController.RegisteredEndpointResponse;
import com.payplatform.notification.service.WebhookSigner;
import com.payplatform.payment.api.PaymentDtos.CreatePaymentRequest;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.PaymentMethod;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Webhook retry behaviour with the test profile's policy: max 4 attempts, backoff 0.2s x2 (cap 1s).
 */
@SuppressWarnings("unchecked") // raw Map responses from TestRestTemplate
class WebhookRetryIT extends IntegrationTestBase {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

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

    private RegisteredEndpointResponse register() {
        return register(server.url());
    }

    private RegisteredEndpointResponse register(String url) {
        return as(merchant).postForObject("/api/v1/webhooks/endpoints",
                new RegisterEndpointRequest(null, url, List.of("payment.captured")),
                RegisteredEndpointResponse.class);
    }

    private UUID capturedEventId() {
        PaymentResponse payment = postIdempotent(as(merchant), "/api/v1/payments", new CreatePaymentRequest(null,
                fixtures.customer(), null, 1_000, "USD", PaymentMethod.CARD, "tok_visa", null), newKey(),
                PaymentResponse.class).getBody();
        return jdbc.queryForObject("SELECT id FROM outbox_events WHERE aggregate_id = ? AND event_type = 'payment.captured'",
                UUID.class, payment.id().toString());
    }

    private Map<String, Object> delivery(UUID eventId) {
        return jdbc.queryForMap("SELECT id, status, attempt_count, last_status_code, last_error FROM webhook_deliveries "
                + "WHERE event_id = ?", eventId);
    }

    @Test
    void failedDeliveriesAreRetriedWithBackoffUntilTheReceiverRecovers() {
        server.respondWith(500, 503);
        register();
        UUID eventId = capturedEventId();

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(delivery(eventId).get("status")).isEqualTo("SUCCEEDED"));
        assertThat(delivery(eventId).get("attempt_count")).isEqualTo(3);
        List<WebhookTestServer.Received> requests = server.received();
        assertThat(requests).hasSize(3);
        assertThat(requests).extracting(r -> r.header(WebhookSigner.EVENT_ID_HEADER)).containsOnly(eventId.toString());
        assertThat(requests).extracting(r -> r.header(WebhookSigner.DELIVERY_ID_HEADER)).hasSize(3).containsOnly(
                requests.get(0).header(WebhookSigner.DELIVERY_ID_HEADER));
        long firstTs = Long.parseLong(requests.get(0).header(WebhookSigner.TIMESTAMP_HEADER));
        long lastTs = Long.parseLong(requests.get(2).header(WebhookSigner.TIMESTAMP_HEADER));
        assertThat(lastTs).isGreaterThanOrEqualTo(firstTs);
    }

    @Test
    void deliveryIsMarkedDeadAfterMaxAttemptsAndCanBeRetriedManually() {
        server.setDefaultCode(500);
        register();
        UUID eventId = capturedEventId();

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(delivery(eventId).get("status")).isEqualTo("DEAD"));
        Map<String, Object> dead = delivery(eventId);
        assertThat(dead.get("attempt_count")).isEqualTo(4);
        assertThat(dead.get("last_status_code")).isEqualTo(500);
        assertThat(server.received()).hasSize(4);

        server.setDefaultCode(204);
        ResponseEntity<Map> retry = as(merchant).postForEntity(
                "/api/v1/webhooks/deliveries/" + dead.get("id") + "/retry", null, Map.class);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(delivery(eventId).get("status")).isEqualTo("SUCCEEDED"));
        assertThat(server.received()).hasSize(5);

        ResponseEntity<Map> notDead = as(merchant).postForEntity(
                "/api/v1/webhooks/deliveries/" + dead.get("id") + "/retry", null, Map.class);
        assertThat(problemCode(notDead)).isEqualTo("DELIVERY_NOT_DEAD");
    }

    @Test
    void unreachableEndpointIsRetriedAndErrorRecorded() {
        String url = server.url();
        server.close(); // nothing listens on the registered port any more
        register(url);
        UUID eventId = capturedEventId();

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(delivery(eventId).get("status")).isEqualTo("DEAD"));
        assertThat((String) delivery(eventId).get("last_error")).isNotBlank();
        assertThat(delivery(eventId).get("last_status_code")).isNull();
    }

    @Test
    void deactivatingAnEndpointStopsFurtherAttempts() {
        server.setDefaultCode(500);
        RegisteredEndpointResponse endpoint = register();
        UUID eventId = capturedEventId();
        await().atMost(TIMEOUT).until(() -> !server.received().isEmpty());

        as(merchant).postForObject("/api/v1/webhooks/endpoints/" + endpoint.id() + "/deactivate", null, Map.class);

        await().atMost(TIMEOUT).untilAsserted(() -> {
            Map<String, Object> d = delivery(eventId);
            assertThat(d.get("status")).isEqualTo("DEAD");
            assertThat(d.get("last_error")).isIn("Endpoint disabled", "HTTP 500");
        });
        int attemptsAtDeath = server.received().size();
        await().pollDelay(Duration.ofSeconds(2)).atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(server.received()).hasSize(attemptsAtDeath));
    }

    @Test
    void merchantsCanOnlyManageTheirOwnWebhooks() {
        RegisteredEndpointResponse endpoint = register();
        MerchantCredentials other = fixtures.merchant(290);
        ResponseEntity<Map> response = as(other).postForEntity(
                "/api/v1/webhooks/endpoints/" + endpoint.id() + "/deactivate", null, Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(as(other).getForObject("/api/v1/webhooks/endpoints", List.class)).isEmpty();
    }
}
