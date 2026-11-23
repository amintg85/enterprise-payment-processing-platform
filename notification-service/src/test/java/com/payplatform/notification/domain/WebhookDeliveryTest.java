package com.payplatform.notification.domain;

import com.payplatform.core.error.PlatformException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookDeliveryTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private WebhookDelivery delivery() {
        return new WebhookDelivery(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "payment.captured", "{}", T0);
    }

    @Test
    void failureSchedulesRetryAndSuccessCompletes() {
        WebhookDelivery d = delivery();
        assertThat(d.isDue(T0)).isTrue();
        d.recordFailure(500, "HTTP 500", T0.plusSeconds(10), T0);
        assertThat(d.getStatus()).isEqualTo(DeliveryStatus.RETRYING);
        assertThat(d.isDue(T0.plusSeconds(9))).isFalse();
        assertThat(d.isDue(T0.plusSeconds(10))).isTrue();
        d.recordSuccess(204, T0.plusSeconds(10));
        assertThat(d.getStatus()).isEqualTo(DeliveryStatus.SUCCEEDED);
        assertThat(d.getAttemptCount()).isEqualTo(2);
        assertThat(d.isDue(T0.plusSeconds(100))).isFalse();
    }

    @Test
    void exhaustedDeliveryIsDeadAndCanBeRetriedManually() {
        WebhookDelivery d = delivery();
        d.recordFailure(null, "connection refused", null, T0);
        assertThat(d.getStatus()).isEqualTo(DeliveryStatus.DEAD);
        d.scheduleManualRetry(T0.plusSeconds(60));
        assertThat(d.getStatus()).isEqualTo(DeliveryStatus.RETRYING);
        assertThat(d.getAttemptCount()).isZero();
        assertThat(d.isDue(T0.plusSeconds(60))).isTrue();
        assertThatThrownBy(() -> d.scheduleManualRetry(T0)).isInstanceOf(PlatformException.class);
    }

    @Test
    void endpointSubscriptionMatching() {
        WebhookEndpoint all = new WebhookEndpoint(UUID.randomUUID(), "https://x", "s", List.of(), T0);
        WebhookEndpoint some = new WebhookEndpoint(UUID.randomUUID(), "https://x", "s",
                List.of("payment.captured", "refund.succeeded"), T0);
        assertThat(all.subscribesTo("order.paid")).isTrue();
        assertThat(some.subscribesTo("refund.succeeded")).isTrue();
        assertThat(some.subscribesTo("payment.failed")).isFalse();
    }
}
