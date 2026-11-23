package com.payplatform.app.order;

import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.order.api.OrderDtos.TaxRateRequest;
import com.payplatform.order.api.OrderDtos.UpdateProductRequest;
import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.service.CatalogService;
import com.payplatform.order.service.OrderView;
import com.payplatform.payment.api.PaymentDtos.CreatePaymentRequest;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.PaymentMethod;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that Redis-cached reference data (products, coupons, tax rates, merchant settings)
 * never serves values that contradict committed database state.
 */
class CacheConsistencyIT extends IntegrationTestBase {

    @Autowired
    private CatalogService catalog;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private PlatformTransactionManager txManager;

    private static String productKey(UUID productId) {
        return "epp:products::" + productId;
    }

    @Test
    void productPriceUpdateIsVisibleToTheNextOrder() {
        MerchantCredentials merchant = fixtures.merchant(0);
        UUID product = fixtures.product(merchant.id(), "CACHED", 1_000, TaxCategory.EXEMPT, 10);
        OrderTestClient orders = new OrderTestClient(as(merchant));

        orders.addItem(orders.create(fixtures.customer(), "US-CA").id(), product, 1);
        assertThat(redis.hasKey(productKey(product))).isTrue();

        as(merchant).patchForObject("/api/v1/products/" + product, new UpdateProductRequest(null, 1_500L, null, null),
                Map.class);
        assertThat(redis.hasKey(productKey(product))).isFalse();

        OrderView next = orders.addItem(orders.create(fixtures.customer(), "US-CA").id(), product, 1);
        assertThat(next.items().get(0).unitPriceMinor()).isEqualTo(1_500);
    }

    @Test
    void evictionIsDeferredUntilCommitAndSkippedOnRollback() {
        MerchantCredentials merchant = fixtures.merchant(0);
        UUID product = fixtures.product(merchant.id(), "TXAWARE", 1_000, TaxCategory.EXEMPT, 10);
        catalog.view(product);
        TransactionTemplate tx = new TransactionTemplate(txManager);

        tx.executeWithoutResult(status -> {
            catalog.update(product, merchant.id(), null, 2_000L, null, null);
            // Still cached inside the transaction: evicting now would let a concurrent reader
            // re-cache the old committed row before this update commits.
            assertThat(redis.hasKey(productKey(product))).isTrue();
            status.setRollbackOnly();
        });
        assertThat(redis.hasKey(productKey(product))).isTrue();
        assertThat(catalog.view(product).unitPriceMinor()).isEqualTo(1_000);

        tx.executeWithoutResult(status -> catalog.update(product, merchant.id(), null, 2_000L, null, null));
        assertThat(redis.hasKey(productKey(product))).isFalse();
        assertThat(catalog.view(product).unitPriceMinor()).isEqualTo(2_000);
    }

    @Test
    void merchantFeeChangeAppliesToTheNextCapture() {
        MerchantCredentials merchant = fixtures.merchant(290);
        CreatePaymentRequest request = new CreatePaymentRequest(null, fixtures.customer(), null, 10_000, "USD",
                PaymentMethod.CARD, "tok_visa", null);

        assertThat(postIdempotent(as(merchant), "/api/v1/payments", request, newKey(), PaymentResponse.class)
                .getBody().feeMinor()).isEqualTo(290);
        assertThat(redis.hasKey("epp:merchants::" + merchant.id())).isTrue();

        asAdmin().patchForObject("/api/v1/admin/merchants/" + merchant.id(), Map.of("feeBps", 500), Map.class);

        assertThat(postIdempotent(as(merchant), "/api/v1/payments", request, newKey(), PaymentResponse.class)
                .getBody().feeMinor()).isEqualTo(500);
    }

    @Test
    void taxRateChangeAppliesToSubsequentPricing() {
        String region = "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        for (TaxCategory category : TaxCategory.values()) {
            asAdmin().put("/api/v1/admin/tax-rates", new TaxRateRequest(region, category, 1_000));
        }
        MerchantCredentials merchant = fixtures.merchant(0);
        UUID product = fixtures.product(merchant.id(), "TAXED", 1_000, TaxCategory.STANDARD, 10);
        OrderTestClient orders = new OrderTestClient(as(merchant));

        OrderView order = orders.create(fixtures.customer(), region);
        assertThat(orders.addItem(order.id(), product, 1).taxMinor()).isEqualTo(100);

        asAdmin().put("/api/v1/admin/tax-rates", new TaxRateRequest(region, TaxCategory.STANDARD, 2_000));
        assertThat(orders.addItem(order.id(), product, 1).taxMinor()).isEqualTo(400);
    }

    @Test
    void deactivatedCouponIsRejectedEvenAfterBeingCached() {
        MerchantCredentials merchant = fixtures.merchant(0);
        UUID product = fixtures.product(merchant.id(), "CPN", 5_000, TaxCategory.EXEMPT, 10);
        UUID coupon = fixtures.coupon(merchant.id(), "FLASH", CouponType.PERCENT, 2_000, 0, null);
        OrderTestClient orders = new OrderTestClient(as(merchant));

        OrderView first = orders.create(fixtures.customer(), "US-CA");
        orders.addItem(first.id(), product, 1);
        assertThat(orders.applyCoupon(first.id(), "FLASH", OrderView.class).getBody().discountMinor()).isEqualTo(1_000);

        as(merchant).postForObject("/api/v1/coupons/" + coupon + "/deactivate", null, Map.class);

        OrderView second = orders.create(fixtures.customer(), "US-CA");
        orders.addItem(second.id(), product, 1);
        ResponseEntity<Map> rejected = orders.applyCoupon(second.id(), "FLASH", Map.class);
        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemCode(rejected)).isEqualTo("COUPON_NOT_VALID");

        // The order that already had the coupon is re-priced without it at checkout.
        OrderView paid = orders.checkout(first.id(), "tok_visa", null, OrderView.class).getBody();
        assertThat(paid.discountMinor()).isZero();
        assertThat(paid.totalMinor()).isEqualTo(5_000);
    }

    @Test
    void cacheEntryDeletedOutOfBandIsRepopulatedFromDatabase() {
        MerchantCredentials merchant = fixtures.merchant(0);
        UUID product = fixtures.product(merchant.id(), "REPOP", 700, TaxCategory.EXEMPT, 10);
        catalog.view(product);
        redis.delete(productKey(product));
        assertThat(catalog.view(product).unitPriceMinor()).isEqualTo(700);
        assertThat(redis.hasKey(productKey(product))).isTrue();
        assertThat(redis.opsForValue().get(productKey(product))).contains("\"unitPriceMinor\":700");
    }
}
