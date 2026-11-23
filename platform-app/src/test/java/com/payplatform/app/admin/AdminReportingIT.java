package com.payplatform.app.admin;

import com.payplatform.admin.api.AdminMerchantController.OnboardMerchantRequest;
import com.payplatform.admin.api.AdminOperationsController.ReconciliationRunResponse;
import com.payplatform.admin.api.AdminPaymentController.PaymentDetail;
import com.payplatform.admin.service.MerchantReportService.CurrencySummary;
import com.payplatform.admin.service.MerchantReportService.MerchantReport;
import com.payplatform.admin.service.OperationsService.OpsSummary;
import com.payplatform.admin.service.ReconciliationService.Finding;
import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.ledger.service.AccountKey;
import com.payplatform.payment.api.PaymentDtos.CreatePaymentRequest;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.refund.api.RefundController.CreateRefundRequest;
import com.payplatform.refund.api.RefundController.RefundResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SuppressWarnings("unchecked") // raw Map responses from TestRestTemplate
class AdminReportingIT extends IntegrationTestBase {

    private PaymentResponse pay(MerchantCredentials merchant, long amount, String token) {
        return postIdempotent(as(merchant), "/api/v1/payments", new CreatePaymentRequest(null, fixtures.customer(), null,
                amount, "USD", PaymentMethod.CARD, token, null), newKey(), PaymentResponse.class).getBody();
    }

    private void refund(MerchantCredentials merchant, UUID paymentId, long amount) {
        postIdempotent(as(merchant), "/api/v1/payments/" + paymentId + "/refunds",
                new CreateRefundRequest(amount, null), newKey(), RefundResponse.class);
    }

    private ReconciliationRunResponse reconcile() {
        ResponseEntity<ReconciliationRunResponse> run = asAdmin().postForEntity("/api/v1/admin/reconciliation/runs",
                null, ReconciliationRunResponse.class);
        assertThat(run.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return run.getBody();
    }

    private String reportUrl(UUID merchantId) {
        Instant now = Instant.now();
        return "/api/v1/reports/merchants/" + merchantId + "/summary?from=" + now.minus(Duration.ofHours(1))
                + "&to=" + now.plus(Duration.ofHours(1));
    }

    @Test
    void merchantReportMatchesPaymentsRefundsAndLedger() {
        MerchantCredentials merchant = fixtures.merchant(250);
        PaymentResponse big = pay(merchant, 10_000, "tok_visa");
        pay(merchant, 4_000, "tok_visa");
        pay(merchant, 500, "tok_decline");
        refund(merchant, big.id(), 1_000);

        MerchantReport report = as(merchant).getForObject(reportUrl(merchant.id()), MerchantReport.class);

        assertThat(report.currencies()).hasSize(1);
        CurrencySummary usd = report.currencies().get(0);
        assertThat(usd.paymentCount()).isEqualTo(3);
        assertThat(usd.countByStatus()).containsEntry("PARTIALLY_REFUNDED", 1L).containsEntry("CAPTURED", 1L)
                .containsEntry("FAILED", 1L);
        assertThat(usd.capturedMinor()).isEqualTo(14_000);
        assertThat(usd.refundedMinor()).isEqualTo(1_000);
        assertThat(usd.feesMinor()).isEqualTo(350);
        assertThat(usd.netMinor()).isEqualTo(12_650);
        assertThat(usd.netMinor()).isEqualTo(fixtures.balance(AccountKey.merchant(merchant.id(), "USD")));
        assertThat(report.daily()).singleElement().satisfies(d -> assertThat(d.capturedMinor()).isEqualTo(14_000));
    }

    @Test
    void merchantsCanOnlyReadTheirOwnReport() {
        MerchantCredentials a = fixtures.merchant(100);
        MerchantCredentials b = fixtures.merchant(100);
        assertThat(as(a).getForEntity(reportUrl(b.id()), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(asAdmin().getForEntity(reportUrl(b.id()), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void adminSearchFiltersAndPaymentDetail() {
        MerchantCredentials merchant = fixtures.merchant(290);
        PaymentResponse small = pay(merchant, 1_000, "tok_visa");
        pay(merchant, 5_000, "tok_decline");
        pay(merchant, 9_000, "tok_visa");
        refund(merchant, small.id(), 200);

        Map<?, ?> captured = asAdmin().getForObject("/api/v1/admin/payments?merchantId=" + merchant.id()
                + "&status=CAPTURED", Map.class);
        assertThat(((Number) captured.get("totalElements")).intValue()).isEqualTo(1);
        Map<?, ?> large = asAdmin().getForObject("/api/v1/admin/payments?merchantId=" + merchant.id()
                + "&minAmountMinor=4000&sort=amountMinor&direction=ASC", Map.class);
        List<Map<String, Object>> items = (List<Map<String, Object>>) large.get("items");
        assertThat(items).extracting(i -> ((Number) i.get("amountMinor")).longValue()).containsExactly(5_000L, 9_000L);
        assertThat(asAdmin().getForEntity("/api/v1/admin/payments?sort=customerId", Map.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        PaymentDetail detail = asAdmin().getForObject("/api/v1/admin/payments/" + small.id(), PaymentDetail.class);
        assertThat(detail.payment().refundedAmountMinor()).isEqualTo(200);
        assertThat(detail.refunds()).hasSize(1);
        assertThat(detail.attempts()).hasSize(2);
        assertThat(detail.captureLedgerEntries()).hasSize(3);
    }

    @Test
    void auditLogRecordsWhoMovedMoney() {
        MerchantCredentials merchant = fixtures.merchant(290);
        PaymentResponse payment = pay(merchant, 3_000, "tok_visa");
        refund(merchant, payment.id(), 500);

        Map<?, ?> page = asAdmin().getForObject("/api/v1/admin/audit-logs?merchantId=" + merchant.id(), Map.class);
        List<Map<String, Object>> entries = (List<Map<String, Object>>) page.get("items");
        assertThat(entries).extracting(e -> e.get("action"))
                .contains("MERCHANT_ONBOARDED", "PAYMENT_CREATED", "PAYMENT_CAPTURED", "REFUND_CREATED");
        assertThat(entries).filteredOn(e -> "PAYMENT_CAPTURED".equals(e.get("action")))
                .singleElement().satisfies(e -> {
                    assertThat(e.get("actor")).isEqualTo(merchant.username());
                    assertThat(e.get("entityId")).isEqualTo(payment.id().toString());
                });
    }

    @Test
    void reconciliationIsCleanForConsistentData() {
        MerchantCredentials merchant = fixtures.merchant(290);
        PaymentResponse payment = pay(merchant, 8_000, "tok_visa");
        refund(merchant, payment.id(), 3_000);

        ReconciliationRunResponse run = reconcile();
        assertThat(run.findings()).isEmpty();
        assertThat(run.status()).isEqualTo("CLEAN");
        assertThat(run.triggeredBy()).isEqualTo(ADMIN_USER);
    }

    @Test
    void reconciliationDetectsBalanceDrift() {
        MerchantCredentials merchant = fixtures.merchant(290);
        pay(merchant, 2_000, "tok_visa");
        UUID accountId = jdbc.queryForObject("SELECT id FROM ledger_accounts WHERE account_type = 'MERCHANT' AND owner_id = ?",
                UUID.class, merchant.id().toString());
        jdbc.update("UPDATE ledger_accounts SET balance_minor = balance_minor + 1 WHERE id = ?", accountId);
        try {
            ReconciliationRunResponse run = reconcile();
            assertThat(run.status()).isEqualTo("MISMATCHES_FOUND");
            assertThat(run.findings()).extracting(Finding::check, Finding::reference)
                    .contains(org.assertj.core.groups.Tuple.tuple("ACCOUNT_BALANCE_DRIFT", accountId.toString()));
            assertThat(run.findings()).extracting(Finding::check).contains("NON_ZERO_CURRENCY_TOTAL");
        } finally {
            jdbc.update("UPDATE ledger_accounts SET balance_minor = balance_minor - 1 WHERE id = ?", accountId);
        }
        assertThat(reconcile().status()).isEqualTo("CLEAN");
    }

    @Test
    void reconciliationDetectsPaymentRefundMismatch() {
        MerchantCredentials merchant = fixtures.merchant(290);
        PaymentResponse payment = pay(merchant, 2_000, "tok_visa");
        jdbc.update("UPDATE payments SET refunded_amount_minor = 1 WHERE id = ?", payment.id());
        try {
            assertThat(reconcile().findings()).extracting(Finding::check, Finding::reference)
                    .contains(org.assertj.core.groups.Tuple.tuple("REFUND_TOTAL_MISMATCH", payment.id().toString()));
        } finally {
            jdbc.update("UPDATE payments SET refunded_amount_minor = 0 WHERE id = ?", payment.id());
        }
    }

    @Test
    void opsSummaryReportsAsyncBacklogs() {
        OpsSummary summary = asAdmin().getForObject("/api/v1/admin/ops/summary", OpsSummary.class);
        assertThat(summary.outboxBacklog()).isGreaterThanOrEqualTo(0);
        assertThat(summary.generatedAt()).isNotNull();
        assertThat(summary.checkoutsStuckOver15Minutes()).isZero();
    }

    @Test
    void onboardingThroughTheApiCreatesAWorkingMerchantLogin() {
        String username = "onboard-" + UUID.randomUUID().toString().substring(0, 8);
        ResponseEntity<Map> created = asAdmin().postForEntity("/api/v1/admin/merchants",
                new OnboardMerchantRequest("Acme Ltd", 199, username, "a-long-enough-password"), Map.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(rest.withBasicAuth(username, "a-long-enough-password")
                .getForEntity("/api/v1/ledger/balances", List.class).getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<Map> duplicate = asAdmin().postForEntity("/api/v1/admin/merchants",
                new OnboardMerchantRequest("Acme 2", 199, username, "a-long-enough-password"), Map.class);
        assertThat(problemCode(duplicate)).isEqualTo("USERNAME_TAKEN");
        ResponseEntity<Map> weak = asAdmin().postForEntity("/api/v1/admin/merchants",
                new OnboardMerchantRequest("Acme 3", 199, "x" + username, "short"), Map.class);
        assertThat(weak.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
