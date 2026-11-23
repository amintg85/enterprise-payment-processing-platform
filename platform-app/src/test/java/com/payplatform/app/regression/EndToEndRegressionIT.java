package com.payplatform.app.regression;

import com.payplatform.admin.api.AdminMerchantController.MerchantResponse;
import com.payplatform.admin.api.AdminMerchantController.OnboardMerchantRequest;
import com.payplatform.admin.api.AdminOperationsController.ReconciliationRunResponse;
import com.payplatform.admin.api.AdminPaymentController.PaymentDetail;
import com.payplatform.admin.service.MerchantReportService.MerchantReport;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.app.support.WebhookTestServer;
import com.payplatform.ledger.api.LedgerDtos.AccountResponse;
import com.payplatform.notification.api.WebhookController.RegisterEndpointRequest;
import com.payplatform.order.api.OrderDtos.AddItemRequest;
import com.payplatform.order.api.OrderDtos.ApplyCouponRequest;
import com.payplatform.order.api.OrderDtos.CheckoutRequest;
import com.payplatform.order.api.OrderDtos.CreateCouponRequest;
import com.payplatform.order.api.OrderDtos.CreateOrderRequest;
import com.payplatform.order.api.OrderDtos.CreateProductRequest;
import com.payplatform.order.api.OrderDtos.ProductResponse;
import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.OrderStatus;
import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.service.OrderView;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.refund.api.RefundController.CreateRefundRequest;
import com.payplatform.refund.api.RefundController.RefundResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Golden-path regression across all six modules, driven only through the public API.
 * The key cross-module invariant: the merchant report's net figure equals the merchant's ledger
 * balance, and reconciliation finds nothing.
 */
class EndToEndRegressionIT extends IntegrationTestBase {

    @Test
    void onboardSellRefundReportAndReconcile() throws Exception {
        // Admin onboards a merchant (3% fee).
        String username = "e2e-" + UUID.randomUUID().toString().substring(0, 8);
        String password = "e2e-merchant-password";
        MerchantResponse onboarded = asAdmin().postForObject("/api/v1/admin/merchants",
                new OnboardMerchantRequest("E2E Store", 300, username, password), MerchantResponse.class);
        TestRestTemplate merchant = rest.withBasicAuth(username, password);

        try (WebhookTestServer hooks = new WebhookTestServer()) {
            merchant.postForObject("/api/v1/webhooks/endpoints", new RegisterEndpointRequest(null, hooks.url(), List.of()),
                    Map.class);

            // Catalog and promotion.
            ProductResponse product = merchant.postForObject("/api/v1/products", new CreateProductRequest(null, "E2E-1",
                    "Headphones", 2_500, "USD", TaxCategory.STANDARD, 10), ProductResponse.class);
            merchant.postForObject("/api/v1/coupons", new CreateCouponRequest(null, "WELCOME10", CouponType.PERCENT,
                    1_000, null, 0, null, null, null), Map.class);

            // Cart: 2 x 2500 = 5000, -10% = 4500, +4% NY tax = 180 -> 4680.
            OrderView order = merchant.postForObject("/api/v1/orders",
                    new CreateOrderRequest(null, "cus_e2e", "USD", "US-NY"), OrderView.class);
            merchant.postForObject("/api/v1/orders/" + order.id() + "/items", new AddItemRequest(product.id(), 2),
                    OrderView.class);
            OrderView priced = merchant.exchange("/api/v1/orders/" + order.id() + "/coupon", HttpMethod.PUT,
                    new HttpEntity<>(new ApplyCouponRequest("WELCOME10")), OrderView.class).getBody();
            assertThat(priced.totalMinor()).isEqualTo(4_680);

            OrderView paid = postIdempotent(merchant, "/api/v1/orders/" + order.id() + "/checkout",
                    new CheckoutRequest(PaymentMethod.CARD, "tok_visa", 4_680L), newKey(), OrderView.class).getBody();
            assertThat(paid.status()).isEqualTo(OrderStatus.PAID);

            RefundResponse refund = postIdempotent(merchant, "/api/v1/payments/" + paid.paymentId() + "/refunds",
                    new CreateRefundRequest(680L, "damaged box"), newKey(), RefundResponse.class).getBody();
            assertThat(refund.amountMinor()).isEqualTo(680);

            // Every lifecycle event reaches the merchant's webhook.
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(hooks.received())
                    .extracting(r -> r.body().replaceAll(".*\"eventType\":\"([^\"]+)\".*", "$1"))
                    .contains("payment.authorized", "payment.captured", "order.paid", "refund.succeeded"));
        }

        // Ledger: 4680 - fee 140 (3% of 4680 = 140.4) - refund 680 = 3860.
        AccountResponse[] balances = merchant(username, password).getForObject("/api/v1/ledger/balances",
                AccountResponse[].class);
        assertThat(balances).singleElement().extracting(AccountResponse::balanceMinor).isEqualTo(3_860L);

        Instant now = Instant.now();
        MerchantReport report = merchant(username, password).getForObject("/api/v1/reports/merchants/" + onboarded.id()
                + "/summary?from=" + now.minusSeconds(3600) + "&to=" + now.plusSeconds(3600), MerchantReport.class);
        assertThat(report.currencies().get(0).feesMinor()).isEqualTo(140);
        assertThat(report.currencies().get(0).netMinor()).isEqualTo(3_860);

        PaymentDetail detail = asAdmin().getForObject("/api/v1/admin/payments/" + jdbc.queryForObject(
                "SELECT payment_id FROM orders WHERE merchant_id = ?", UUID.class, onboarded.id()), PaymentDetail.class);
        assertThat(detail.refunds()).hasSize(1);
        assertThat(detail.captureLedgerEntries()).hasSize(3);

        ReconciliationRunResponse run = asAdmin().postForObject("/api/v1/admin/reconciliation/runs", null,
                ReconciliationRunResponse.class);
        assertThat(run.findings()).isEmpty();
    }

    private TestRestTemplate merchant(String username, String password) {
        return rest.withBasicAuth(username, password);
    }
}
