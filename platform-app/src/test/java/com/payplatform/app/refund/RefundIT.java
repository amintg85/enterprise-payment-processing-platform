package com.payplatform.app.refund;

import com.payplatform.app.support.Concurrency;
import com.payplatform.app.support.Concurrency.Outcome;
import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.ledger.service.AccountKey;
import com.payplatform.payment.api.PaymentDtos.CreatePaymentRequest;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import com.payplatform.refund.api.RefundController.CreateRefundRequest;
import com.payplatform.refund.api.RefundController.RefundResponse;
import com.payplatform.refund.domain.RefundStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class RefundIT extends IntegrationTestBase {

    private MerchantCredentials merchant;

    @BeforeEach
    void setUp() {
        merchant = fixtures.merchant(290);
    }

    private PaymentResponse pay(PaymentMethod method, String customer, long amount, String token, CaptureMode mode) {
        return postIdempotent(as(merchant), "/api/v1/payments",
                new CreatePaymentRequest(null, customer, null, amount, "USD", method, token, mode), newKey(),
                PaymentResponse.class).getBody();
    }

    private PaymentResponse cardPayment(long amount) {
        return pay(PaymentMethod.CARD, fixtures.customer(), amount, "tok_visa", CaptureMode.AUTOMATIC);
    }

    private <T> ResponseEntity<T> refund(UUID paymentId, Long amount, String key, Class<T> type) {
        return postIdempotent(as(merchant), "/api/v1/payments/" + paymentId + "/refunds",
                new CreateRefundRequest(amount, "customer request"), key, type);
    }

    private PaymentResponse payment(UUID id) {
        return as(merchant).getForObject("/api/v1/payments/" + id, PaymentResponse.class);
    }

    private long merchantBalance() {
        return fixtures.balance(AccountKey.merchant(merchant.id(), "USD"));
    }

    @Test
    void partialThenFullRefundUpdatesPaymentAndLedger() {
        PaymentResponse captured = cardPayment(10_000);
        assertThat(merchantBalance()).isEqualTo(9_710);

        RefundResponse partial = refund(captured.id(), 3_000L, newKey(), RefundResponse.class).getBody();
        assertThat(partial.status()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(payment(captured.id()).status()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
        assertThat(merchantBalance()).isEqualTo(6_710);

        RefundResponse rest = refund(captured.id(), null, newKey(), RefundResponse.class).getBody();
        assertThat(rest.amountMinor()).isEqualTo(7_000);
        PaymentResponse refunded = payment(captured.id());
        assertThat(refunded.status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(refunded.refundedAmountMinor()).isEqualTo(10_000);
        // Processing fees are not returned to the merchant on refund.
        assertThat(merchantBalance()).isEqualTo(-290);

        RefundResponse[] history = as(merchant).getForObject("/api/v1/payments/" + captured.id() + "/refunds",
                RefundResponse[].class);
        assertThat(history).extracting(RefundResponse::amountMinor).containsExactly(3_000L, 7_000L);
    }

    @Test
    void invalidRefundsAreRejected() {
        PaymentResponse captured = cardPayment(1_000);
        ResponseEntity<Map> tooMuch = refund(captured.id(), 1_001L, newKey(), Map.class);
        assertThat(tooMuch.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemCode(tooMuch)).isEqualTo("REFUND_EXCEEDS_CAPTURED");

        PaymentResponse authorized = pay(PaymentMethod.CARD, fixtures.customer(), 1_000, "tok_visa", CaptureMode.MANUAL);
        ResponseEntity<Map> notCaptured = refund(authorized.id(), 100L, newKey(), Map.class);
        assertThat(notCaptured.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemCode(notCaptured)).isEqualTo("PAYMENT_NOT_REFUNDABLE");

        ResponseEntity<Map> negative = refund(captured.id(), -5L, newKey(), Map.class);
        assertThat(negative.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(payment(captured.id()).refundedAmountMinor()).isZero();
    }

    @Test
    void retriedRefundRequestIsNotAppliedTwice() {
        PaymentResponse captured = cardPayment(5_000);
        String key = newKey();
        RefundResponse first = refund(captured.id(), 1_000L, key, RefundResponse.class).getBody();
        ResponseEntity<RefundResponse> retry = refund(captured.id(), 1_000L, key, RefundResponse.class);
        assertThat(retry.getBody().id()).isEqualTo(first.id());
        assertThat(payment(captured.id()).refundedAmountMinor()).isEqualTo(1_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refunds WHERE payment_id = ?", Integer.class,
                captured.id())).isEqualTo(1);
    }

    @Test
    void concurrentRefundsNeverExceedCapturedAmount() {
        PaymentResponse captured = cardPayment(1_000);

        List<Outcome<ResponseEntity<Map>>> outcomes = Concurrency.runConcurrently(10,
                i -> () -> refund(captured.id(), 300L, newKey(), Map.class));

        assertThat(outcomes.stream().filter(o -> o.value().getStatusCode() == HttpStatus.CREATED)).hasSize(3);
        assertThat(outcomes.stream().filter(o -> "REFUND_EXCEEDS_CAPTURED".equals(problemCode(o.value())))).hasSize(7);
        assertThat(payment(captured.id()).refundedAmountMinor()).isEqualTo(900);
        assertThat(jdbc.queryForObject("SELECT SUM(amount_minor) FROM refunds WHERE payment_id = ? AND status = 'SUCCEEDED'",
                Long.class, captured.id())).isEqualTo(900);
        assertThat(merchantBalance()).isEqualTo(1_000 - 29 - 900);
    }

    @Test
    void concurrentDuplicateRefundRequestsProduceOneRefund() {
        PaymentResponse captured = cardPayment(2_000);
        String key = newKey();

        List<Outcome<ResponseEntity<Map>>> outcomes = Concurrency.runConcurrently(6,
                i -> () -> refund(captured.id(), 500L, key, Map.class));

        Set<Object> refundIds = outcomes.stream().map(Outcome::value)
                .filter(r -> r.getStatusCode() == HttpStatus.CREATED)
                .map(r -> r.getBody().get("id")).collect(Collectors.toSet());
        assertThat(refundIds).hasSize(1);
        assertThat(outcomes).allMatch(o -> o.value().getStatusCode() == HttpStatus.CREATED
                || o.value().getStatusCode() == HttpStatus.CONFLICT);
        assertThat(payment(captured.id()).refundedAmountMinor()).isEqualTo(500);
    }

    @Test
    void walletRefundCreditsTheCustomerWallet() {
        String customer = fixtures.customer();
        fixtures.topUpWallet(customer, 5_000);
        PaymentResponse paid = pay(PaymentMethod.WALLET, customer, 2_000, null, null);
        assertThat(paid.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(fixtures.balance(AccountKey.customerWallet(customer, "USD"))).isEqualTo(3_000);

        refund(paid.id(), 500L, newKey(), RefundResponse.class);
        assertThat(fixtures.balance(AccountKey.customerWallet(customer, "USD"))).isEqualTo(3_500);
    }

    @Test
    void declinedRefundIsRecordedWithoutMovingMoney() {
        PaymentResponse captured = pay(PaymentMethod.CARD, fixtures.customer(), 3_000, "tok_refund_fail",
                CaptureMode.AUTOMATIC);
        long before = merchantBalance();

        RefundResponse declined = refund(captured.id(), 1_000L, newKey(), RefundResponse.class).getBody();

        assertThat(declined.status()).isEqualTo(RefundStatus.FAILED);
        assertThat(declined.failureMessage()).contains("rejected");
        assertThat(payment(captured.id()).status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(merchantBalance()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE reference_type = 'REFUND' AND reference_id = ?",
                Integer.class, declined.id().toString())).isZero();
    }
}
