package com.payplatform.notification.integration;

import com.payplatform.notification.config.WebhookProperties;
import com.payplatform.notification.service.WebhookSigner;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.util.UUID;

/**
 * HTTP transport for webhook deliveries. Never throws: every outcome is returned as a
 * {@link Result} so the dispatcher can record it. Redirects are not followed for POST requests.
 */
@Component
public class WebhookClient {

    public record Result(boolean success, Integer statusCode, String error) {
    }

    private final RestClient restClient;
    private final Clock clock;

    public WebhookClient(WebhookProperties properties, Clock clock) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeout());
        factory.setReadTimeout(properties.getReadTimeout());
        this.restClient = RestClient.builder().requestFactory(factory).build();
        this.clock = clock;
    }

    public Result send(String url, String secret, UUID deliveryId, UUID eventId, String payload) {
        long timestamp = clock.instant().getEpochSecond();
        try {
            ResponseEntity<Void> response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(WebhookSigner.TIMESTAMP_HEADER, Long.toString(timestamp))
                    .header(WebhookSigner.SIGNATURE_HEADER, WebhookSigner.sign(secret, timestamp, payload))
                    .header(WebhookSigner.EVENT_ID_HEADER, eventId.toString())
                    .header(WebhookSigner.DELIVERY_ID_HEADER, deliveryId.toString())
                    .body(payload)
                    .retrieve()
                    .onStatus(status -> true, (request, resp) -> { })
                    .toBodilessEntity();
            HttpStatusCode status = response.getStatusCode();
            return new Result(status.is2xxSuccessful(), status.value(),
                    status.is2xxSuccessful() ? null : "HTTP " + status.value());
        } catch (RestClientException e) {
            return new Result(false, null, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
