package com.payplatform.app.order;

import com.payplatform.order.api.OrderDtos.AddItemRequest;
import com.payplatform.order.api.OrderDtos.ApplyCouponRequest;
import com.payplatform.order.api.OrderDtos.CheckoutRequest;
import com.payplatform.order.api.OrderDtos.CreateOrderRequest;
import com.payplatform.order.service.OrderView;
import com.payplatform.payment.domain.PaymentMethod;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Thin HTTP client for the order API used by integration tests. */
final class OrderTestClient {

    private final TestRestTemplate client;

    OrderTestClient(TestRestTemplate client) {
        this.client = client;
    }

    OrderView create(String customerId, String region) {
        ResponseEntity<OrderView> r = client.postForEntity("/api/v1/orders",
                new CreateOrderRequest(null, customerId, "USD", region), OrderView.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return r.getBody();
    }

    OrderView addItem(UUID orderId, UUID productId, int quantity) {
        ResponseEntity<OrderView> r = client.postForEntity("/api/v1/orders/" + orderId + "/items",
                new AddItemRequest(productId, quantity), OrderView.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return r.getBody();
    }

    <T> ResponseEntity<T> applyCoupon(UUID orderId, String code, Class<T> type) {
        return client.exchange("/api/v1/orders/" + orderId + "/coupon", HttpMethod.PUT,
                new HttpEntity<>(new ApplyCouponRequest(code)), type);
    }

    <T> ResponseEntity<T> checkout(UUID orderId, String token, Long expectedTotal, Class<T> type) {
        return checkout(orderId, token, expectedTotal, "checkout-" + UUID.randomUUID(), type);
    }

    <T> ResponseEntity<T> checkout(UUID orderId, String token, Long expectedTotal, String key, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return client.exchange("/api/v1/orders/" + orderId + "/checkout", HttpMethod.POST,
                new HttpEntity<>(new CheckoutRequest(PaymentMethod.CARD, token, expectedTotal), headers), type);
    }

    OrderView get(UUID orderId) {
        return client.getForObject("/api/v1/orders/" + orderId, OrderView.class);
    }
}
