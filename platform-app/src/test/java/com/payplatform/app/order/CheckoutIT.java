package com.payplatform.app.order;

import com.payplatform.app.support.Concurrency;
import com.payplatform.app.support.Concurrency.Outcome;
import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.order.api.OrderDtos.UpdateProductRequest;
import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.OrderStatus;
import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.service.OrderView;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.PaymentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CheckoutIT extends IntegrationTestBase {

    private MerchantCredentials merchant;
    private OrderTestClient orders;

    @BeforeEach
    void setUp() {
        merchant = fixtures.merchant(290);
        orders = new OrderTestClient(as(merchant));
    }

    private int stock(UUID productId) {
        return jdbc.queryForObject("SELECT stock_quantity FROM products WHERE id = ?", Integer.class, productId);
    }

    private int redemptions(UUID couponId) {
        return jdbc.queryForObject("SELECT redemption_count FROM coupons WHERE id = ?", Integer.class, couponId);
    }

    @Test
    void checkoutAppliesDiscountAndTaxExactlyAndCapturesPayment() {
        UUID food = fixtures.product(merchant.id(), "FOOD-1", 1_000, TaxCategory.REDUCED, 10);
        UUID tool = fixtures.product(merchant.id(), "TOOL-1", 7_000, TaxCategory.STANDARD, 10);
        UUID coupon = fixtures.coupon(merchant.id(), "SAVE15", CouponType.PERCENT, 1_500, 0, null);

        OrderView order = orders.create(fixtures.customer(), "US-CA");
        orders.addItem(order.id(), food, 3);
        orders.addItem(order.id(), tool, 1);
        OrderView priced = orders.applyCoupon(order.id(), "save15", OrderView.class).getBody();

        // subtotal 10000, discount 1500 (450 food / 1050 tool); tax 7.25%: 2550 -> 184.875 = 185, 5950 -> 431.375 = 431
        assertThat(priced.subtotalMinor()).isEqualTo(10_000);
        assertThat(priced.discountMinor()).isEqualTo(1_500);
        assertThat(priced.taxMinor()).isEqualTo(616);
        assertThat(priced.totalMinor()).isEqualTo(9_116);
        assertThat(priced.items()).extracting(OrderView.Item::lineTotalMinor).containsExactlyInAnyOrder(2_735L, 6_381L);

        ResponseEntity<OrderView> checkout = orders.checkout(order.id(), "tok_visa", 9_116L, OrderView.class);
        assertThat(checkout.getStatusCode()).isEqualTo(HttpStatus.OK);
        OrderView paid = checkout.getBody();
        assertThat(paid.status()).isEqualTo(OrderStatus.PAID);

        PaymentResponse payment = as(merchant).getForObject("/api/v1/payments/" + paid.paymentId(), PaymentResponse.class);
        assertThat(payment.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(payment.capturedAmountMinor()).isEqualTo(9_116);
        assertThat(payment.orderId()).isEqualTo(order.id());
        assertThat(stock(food)).isEqualTo(7);
        assertThat(stock(tool)).isEqualTo(9);
        assertThat(redemptions(coupon)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'order.paid'",
                Integer.class, order.id().toString())).isEqualTo(1);
    }

    @Test
    void concurrentCheckoutsNeverOversellStock() {
        UUID product = fixtures.product(merchant.id(), "LIMITED", 2_500, TaxCategory.STANDARD, 5);
        List<UUID> orderIds = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            OrderView order = orders.create(fixtures.customer(), "US-OR");
            orders.addItem(order.id(), product, 1);
            orderIds.add(order.id());
        }

        List<Outcome<ResponseEntity<Map>>> outcomes = Concurrency.runConcurrently(12,
                i -> () -> orders.checkout(orderIds.get(i), "tok_visa", null, Map.class));

        assertThat(outcomes).allMatch(Outcome::succeeded);
        long paid = outcomes.stream().filter(o -> o.value().getStatusCode() == HttpStatus.OK).count();
        long outOfStock = outcomes.stream().filter(o -> o.value().getStatusCode() == HttpStatus.CONFLICT
                && "OUT_OF_STOCK".equals(problemCode(o.value()))).count();
        assertThat(paid).isEqualTo(5);
        assertThat(outOfStock).isEqualTo(7);
        assertThat(stock(product)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE merchant_id = ? AND status = 'CAPTURED'",
                Integer.class, merchant.id())).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE merchant_id = ? AND status = 'DRAFT'",
                Integer.class, merchant.id())).isEqualTo(7);
    }

    @Test
    void couponRedemptionLimitHoldsUnderConcurrentCheckout() {
        UUID product = fixtures.product(merchant.id(), "BULK", 2_000, TaxCategory.EXEMPT, 100);
        UUID coupon = fixtures.coupon(merchant.id(), "FIRST3", CouponType.FIXED_AMOUNT, 500, 0, 3);
        List<UUID> orderIds = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            OrderView order = orders.create(fixtures.customer(), "US-CA");
            orders.addItem(order.id(), product, 1);
            assertThat(orders.applyCoupon(order.id(), "FIRST3", OrderView.class).getBody().discountMinor()).isEqualTo(500);
            orderIds.add(order.id());
        }

        List<Outcome<ResponseEntity<Map>>> outcomes = Concurrency.runConcurrently(8,
                i -> () -> orders.checkout(orderIds.get(i), "tok_visa", null, Map.class));

        assertThat(outcomes.stream().filter(o -> o.value().getStatusCode() == HttpStatus.OK)).hasSize(3);
        assertThat(outcomes.stream().filter(o -> "COUPON_EXHAUSTED".equals(problemCode(o.value())))).hasSize(5);
        assertThat(redemptions(coupon)).isEqualTo(3);
        assertThat(stock(product)).isEqualTo(97);
    }

    @Test
    void failedPaymentReleasesReservationsAndOrderCanBeRetried() {
        UUID product = fixtures.product(merchant.id(), "GADGET", 3_000, TaxCategory.STANDARD, 2);
        UUID coupon = fixtures.coupon(merchant.id(), "ONCE", CouponType.PERCENT, 1_000, 0, 1);
        OrderView order = orders.create(fixtures.customer(), "US-NY");
        orders.addItem(order.id(), product, 2);
        orders.applyCoupon(order.id(), "ONCE", OrderView.class);

        OrderView failed = orders.checkout(order.id(), "tok_decline", null, OrderView.class).getBody();
        assertThat(failed.status()).isEqualTo(OrderStatus.PAYMENT_FAILED);
        assertThat(failed.failureReason()).isEqualTo("CARD_DECLINED");
        assertThat(stock(product)).isEqualTo(2);
        assertThat(redemptions(coupon)).isZero();

        OrderView paid = orders.checkout(order.id(), "tok_visa", null, OrderView.class).getBody();
        assertThat(paid.status()).isEqualTo(OrderStatus.PAID);
        assertThat(paid.checkoutAttempts()).isEqualTo(2);
        assertThat(paid.paymentId()).isNotEqualTo(failed.paymentId());
        assertThat(stock(product)).isZero();
        assertThat(redemptions(coupon)).isEqualTo(1);
        List<String> keys = jdbc.queryForList("SELECT idempotency_key FROM payments WHERE order_id = ? ORDER BY created_at",
                String.class, order.id());
        assertThat(keys).containsExactly("checkout:" + order.id() + ":1", "checkout:" + order.id() + ":2");
    }

    @Test
    void priceChangeBetweenCartAndCheckoutIsDetected() {
        UUID product = fixtures.product(merchant.id(), "VOLATILE", 1_000, TaxCategory.EXEMPT, 5);
        OrderView order = orders.create(fixtures.customer(), "US-CA");
        long displayedTotal = orders.addItem(order.id(), product, 1).totalMinor();

        as(merchant).patchForObject("/api/v1/products/" + product,
                new UpdateProductRequest(null, 1_200L, null, null), Map.class);

        ResponseEntity<Map> stale = orders.checkout(order.id(), "tok_visa", displayedTotal, Map.class);
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemCode(stale)).isEqualTo("PRICE_CHANGED");
        assertThat(orders.get(order.id()).status()).isEqualTo(OrderStatus.DRAFT);
        assertThat(stock(product)).isEqualTo(5);

        OrderView paid = orders.checkout(order.id(), "tok_visa", 1_200L, OrderView.class).getBody();
        assertThat(paid.status()).isEqualTo(OrderStatus.PAID);
        assertThat(paid.totalMinor()).isEqualTo(1_200);
    }

    @Test
    void checkoutIsIdempotentPerKey() {
        UUID product = fixtures.product(merchant.id(), "IDEM", 500, TaxCategory.EXEMPT, 5);
        OrderView order = orders.create(fixtures.customer(), "US-CA");
        orders.addItem(order.id(), product, 1);
        String key = newKey();

        OrderView first = orders.checkout(order.id(), "tok_visa", null, key, OrderView.class).getBody();
        ResponseEntity<OrderView> replay = orders.checkout(order.id(), "tok_visa", null, key, OrderView.class);

        assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.getBody().paymentId()).isEqualTo(first.paymentId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE order_id = ?", Integer.class, order.id()))
                .isEqualTo(1);
        assertThat(stock(product)).isEqualTo(4);
    }

    @Test
    void storedCheckoutResponseIsNeverReplayedToAnotherMerchant() {
        UUID product = fixtures.product(merchant.id(), "PRIVATE", 900, TaxCategory.EXEMPT, 5);
        OrderView order = orders.create(fixtures.customer(), "US-CA");
        orders.addItem(order.id(), product, 1);
        String key = newKey();
        assertThat(orders.checkout(order.id(), "tok_visa", null, key, OrderView.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        // Same order id, key and body from a different merchant must not see the stored response.
        OrderTestClient intruder = new OrderTestClient(as(fixtures.merchant(290)));
        ResponseEntity<Map> replayAttempt = intruder.checkout(order.id(), "tok_visa", null, key, Map.class);
        assertThat(replayAttempt.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(replayAttempt.getHeaders().getFirst("Idempotent-Replayed")).isNull();
    }

    @Test
    void orderEditingRules() {
        UUID product = fixtures.product(merchant.id(), "RULES", 1_000, TaxCategory.EXEMPT, 5);
        fixtures.coupon(merchant.id(), "BIGSPEND", CouponType.PERCENT, 1_000, 50_000, null);
        OrderView order = orders.create(fixtures.customer(), "US-CA");

        ResponseEntity<Map> empty = orders.checkout(order.id(), "tok_visa", null, Map.class);
        assertThat(problemCode(empty)).isEqualTo("ORDER_EMPTY");

        OrderView withItem = orders.addItem(order.id(), product, 2);
        assertThat(orders.addItem(order.id(), product, 1).items()).singleElement()
                .extracting(OrderView.Item::quantity).isEqualTo(3);
        assertThat(problemCode(orders.applyCoupon(order.id(), "BIGSPEND", Map.class))).isEqualTo("COUPON_MIN_ORDER_NOT_MET");
        assertThat(problemCode(orders.applyCoupon(order.id(), "NOPE", Map.class))).isEqualTo("COUPON_NOT_FOUND");

        UUID itemId = withItem.items().get(0).id();
        as(merchant).delete("/api/v1/orders/" + order.id() + "/items/" + itemId);
        assertThat(orders.get(order.id()).totalMinor()).isZero();

        orders.addItem(order.id(), product, 1);
        orders.checkout(order.id(), "tok_visa", null, OrderView.class);
        ResponseEntity<Map> afterPaid = as(merchant).postForEntity("/api/v1/orders/" + order.id() + "/items",
                Map.of("productId", product, "quantity", 1), Map.class);
        assertThat(afterPaid.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemCode(afterPaid)).isEqualTo("ORDER_NOT_EDITABLE");

        ResponseEntity<Map> unknownRegion = as(merchant).postForEntity("/api/v1/orders",
                Map.of("customerId", "c", "currency", "USD", "taxRegion", "XX-NOWHERE"), Map.class);
        assertThat(problemCode(unknownRegion)).isEqualTo("UNKNOWN_TAX_REGION");
    }
}
