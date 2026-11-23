package com.payplatform.app;

import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.ledger.api.LedgerDtos.TopUpRequest;
import com.payplatform.ledger.api.LedgerDtos.TopUpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boundary validation that protects storage limits and arithmetic from hostile or buggy input.
 */
class InputValidationIT extends IntegrationTestBase {

    @Test
    void walletTopUpIsIdempotentAndAcceptsLongKeys() {
        String customer = fixtures.customer();
        String longKey = "k".repeat(255);
        TopUpRequest request = new TopUpRequest(2_500, "usd");

        ResponseEntity<TopUpResponse> first = postIdempotent(asAdmin(), "/api/v1/admin/wallets/" + customer + "/top-ups",
                request, longKey, TopUpResponse.class);
        ResponseEntity<TopUpResponse> replay = postIdempotent(asAdmin(), "/api/v1/admin/wallets/" + customer + "/top-ups",
                request, longKey, TopUpResponse.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(first.getBody().balanceMinor()).isEqualTo(2_500);
        assertThat(replay.getBody().balanceMinor()).isEqualTo(2_500);
        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
    }

    @Test
    void invalidCustomerIdIsRejectedWithBadRequest() {
        ResponseEntity<Map> response = postIdempotent(asAdmin(), "/api/v1/admin/wallets/" + "x".repeat(101) + "/top-ups",
                new TopUpRequest(100, "USD"), newKey(), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void absurdProductPriceIsRejectedBeforeItCanOverflowPricing() {
        MerchantCredentials merchant = fixtures.merchant(0);
        ResponseEntity<Map> response = as(merchant).postForEntity("/api/v1/products", Map.of(
                "sku", "HUGE", "name", "Overflow", "unitPriceMinor", Long.MAX_VALUE / 10, "currency", "USD",
                "taxCategory", "STANDARD", "stockQuantity", 1), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(problemCode(response)).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void webhookSubscriptionToUnknownEventTypeIsRejected() {
        MerchantCredentials merchant = fixtures.merchant(0);
        ResponseEntity<Map> response = as(merchant).postForEntity("/api/v1/webhooks/endpoints", Map.of(
                "url", "http://127.0.0.1:9/hook", "eventTypes", java.util.List.of("payment.capturd")), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(problemCode(response)).isEqualTo("INVALID_EVENT_TYPE");
    }

    @Test
    void malformedJsonIsAClientError() {
        MerchantCredentials merchant = fixtures.merchant(0);
        org.springframework.http.HttpHeaders headers = idempotencyKey(newKey());
        ResponseEntity<Map> response = as(merchant).postForEntity("/api/v1/payments",
                new org.springframework.http.HttpEntity<>("{\"amountMinor\": \"lots\"", headers), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
