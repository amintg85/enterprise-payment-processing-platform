package com.payplatform.app.payment;

import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.core.merchant.MerchantService;
import com.payplatform.core.merchant.MerchantStatus;
import com.payplatform.ledger.service.AccountKey;
import com.payplatform.payment.api.PaymentDtos.AttemptResponse;
import com.payplatform.payment.api.PaymentDtos.CaptureRequest;
import com.payplatform.payment.api.PaymentDtos.CreatePaymentRequest;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.PaymentAttempt.Operation;
import com.payplatform.payment.domain.PaymentAttempt.Outcome;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@SuppressWarnings("unchecked") // raw Map responses from TestRestTemplate
class PaymentApiIT extends IntegrationTestBase {

    @Autowired
    private MerchantService merchantService;

    private MerchantCredentials merchant;
    private String customer;

    @BeforeEach
    void setUp() {
        merchant = fixtures.merchant(290);
        customer = fixtures.customer();
    }

    private CreatePaymentRequest card(long amount, String token, CaptureMode mode) {
        return new CreatePaymentRequest(null, customer, null, amount, "USD", PaymentMethod.CARD, token, mode);
    }

    private PaymentResponse create(CreatePaymentRequest request) {
        ResponseEntity<PaymentResponse> response = postIdempotent(as(merchant), "/api/v1/payments", request, newKey(),
                PaymentResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody();
    }

    private AttemptResponse[] attempts(UUID paymentId) {
        return as(merchant).getForObject("/api/v1/payments/" + paymentId + "/attempts", AttemptResponse[].class);
    }

    private long merchantBalance() {
        return fixtures.balance(AccountKey.merchant(merchant.id(), "USD"));
    }

    @Test
    void automaticCaptureBooksNetAmountForMerchantAndFeeForPlatform() {
        long feesBefore = fixtures.balance(AccountKey.fees("USD"));

        PaymentResponse payment = create(card(10_000, "tok_visa", CaptureMode.AUTOMATIC));

        assertThat(payment.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(payment.capturedAmountMinor()).isEqualTo(10_000);
        assertThat(payment.feeMinor()).isEqualTo(290);
        assertThat(merchantBalance()).isEqualTo(9_710);
        assertThat(fixtures.balance(AccountKey.fees("USD")) - feesBefore).isEqualTo(290);
        Long journalTotal = jdbc.queryForObject("""
                SELECT SUM(e.amount_minor) FROM journal_entries j JOIN ledger_entries e ON e.journal_id = j.id
                WHERE j.reference_type = 'PAYMENT_CAPTURE' AND j.reference_id = ? AND e.direction = 'DEBIT'
                """, Long.class, payment.id().toString());
        assertThat(journalTotal).isEqualTo(10_000);
    }

    @Test
    void manualCaptureSupportsPartialCaptureOnlyOnce() {
        PaymentResponse authorized = create(card(5_000, "tok_visa", CaptureMode.MANUAL));
        assertThat(authorized.status()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(merchantBalance()).isZero();

        PaymentResponse captured = as(merchant).postForObject("/api/v1/payments/" + authorized.id() + "/capture",
                new CaptureRequest(3_000L), PaymentResponse.class);
        assertThat(captured.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(captured.capturedAmountMinor()).isEqualTo(3_000);
        assertThat(captured.feeMinor()).isEqualTo(87); // 3000 * 2.9% = 87

        ResponseEntity<Map> second = as(merchant).postForEntity("/api/v1/payments/" + authorized.id() + "/capture",
                null, Map.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(problemCode(second)).isEqualTo("INVALID_PAYMENT_STATE");
        assertThat(merchantBalance()).isEqualTo(2_913);
    }

    @Test
    void captureAboveAuthorizedAmountIsRejected() {
        PaymentResponse authorized = create(card(5_000, "tok_visa", CaptureMode.MANUAL));
        ResponseEntity<Map> response = as(merchant).postForEntity("/api/v1/payments/" + authorized.id() + "/capture",
                new CaptureRequest(5_001L), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemCode(response)).isEqualTo("INVALID_CAPTURE_AMOUNT");
    }

    @Test
    void voidedPaymentCannotBeCaptured() {
        PaymentResponse authorized = create(card(5_000, "tok_visa", CaptureMode.MANUAL));
        PaymentResponse voided = as(merchant).postForObject("/api/v1/payments/" + authorized.id() + "/void", null,
                PaymentResponse.class);
        assertThat(voided.status()).isEqualTo(PaymentStatus.VOIDED);

        ResponseEntity<Map> capture = as(merchant).postForEntity("/api/v1/payments/" + authorized.id() + "/capture",
                null, Map.class);
        assertThat(capture.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(merchantBalance()).isZero();
    }

    @Test
    void declinedCardFailsWithoutTouchingTheLedger() {
        PaymentResponse payment = create(card(2_500, "tok_decline", CaptureMode.AUTOMATIC));
        assertThat(payment.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.failureCode()).isEqualTo("CARD_DECLINED");
        assertThat(attempts(payment.id())).extracting(AttemptResponse::operation, AttemptResponse::outcome)
                .containsExactly(tuple(Operation.AUTHORIZE, Outcome.DECLINED));
        assertThat(merchantBalance()).isZero();
    }

    @Test
    void transientProcessorErrorsAreRetriedTransparently() {
        PaymentResponse payment = create(card(1_000, "tok_flaky", CaptureMode.AUTOMATIC));
        assertThat(payment.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(attempts(payment.id())).extracting(AttemptResponse::operation, AttemptResponse::outcome)
                .containsExactly(
                        tuple(Operation.AUTHORIZE, Outcome.ERROR),
                        tuple(Operation.AUTHORIZE, Outcome.ERROR),
                        tuple(Operation.AUTHORIZE, Outcome.SUCCEEDED),
                        tuple(Operation.CAPTURE, Outcome.SUCCEEDED));
    }

    @Test
    void processorOutageFailsPaymentAfterRetryBudget() {
        PaymentResponse payment = create(card(1_000, "tok_unavailable", CaptureMode.AUTOMATIC));
        assertThat(payment.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.failureCode()).isEqualTo("PROCESSOR_UNAVAILABLE");
        assertThat(attempts(payment.id())).hasSize(3).allMatch(a -> a.outcome() == Outcome.ERROR);
    }

    @Test
    void declinedManualCaptureLeavesPaymentAuthorizedAndRecordsAttempt() {
        PaymentResponse authorized = create(card(1_000, "tok_capture_fail", CaptureMode.MANUAL));
        ResponseEntity<Map> capture = as(merchant).postForEntity("/api/v1/payments/" + authorized.id() + "/capture",
                null, Map.class);
        assertThat(capture.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemCode(capture)).isEqualTo("CAPTURE_DECLINED");
        assertThat(as(merchant).getForObject("/api/v1/payments/" + authorized.id(), PaymentResponse.class).status())
                .isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(attempts(authorized.id())).extracting(AttemptResponse::operation, AttemptResponse::outcome)
                .contains(tuple(Operation.CAPTURE, Outcome.DECLINED));
        assertThat(merchantBalance()).isZero();
    }

    @Test
    void failedAutomaticCaptureReleasesTheCardAuthorization() {
        PaymentResponse payment = create(card(1_000, "tok_capture_fail", CaptureMode.AUTOMATIC));
        assertThat(payment.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.failureCode()).isEqualTo("CAPTURE_DECLINED");
        assertThat(attempts(payment.id())).extracting(AttemptResponse::operation, AttemptResponse::outcome)
                .contains(tuple(Operation.VOID, Outcome.SUCCEEDED));
        assertThat(merchantBalance()).isZero();
    }

    @Test
    void retryWithSameIdempotencyKeyReplaysOriginalResponse() {
        String key = newKey();
        CreatePaymentRequest request = card(4_200, "tok_visa", CaptureMode.AUTOMATIC);
        ResponseEntity<PaymentResponse> first = postIdempotent(as(merchant), "/api/v1/payments", request, key,
                PaymentResponse.class);
        ResponseEntity<PaymentResponse> second = postIdempotent(as(merchant), "/api/v1/payments", request, key,
                PaymentResponse.class);

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getBody().id()).isEqualTo(first.getBody().id());
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE merchant_id = ?", Integer.class,
                merchant.id())).isEqualTo(1);
        assertThat(merchantBalance()).isEqualTo(4_200 - 122);
    }

    @Test
    void reusingKeyWithDifferentPayloadIsRejected() {
        String key = newKey();
        postIdempotent(as(merchant), "/api/v1/payments", card(1_000, "tok_visa", CaptureMode.AUTOMATIC), key,
                PaymentResponse.class);
        ResponseEntity<Map> reuse = postIdempotent(as(merchant), "/api/v1/payments",
                card(2_000, "tok_visa", CaptureMode.AUTOMATIC), key, Map.class);
        assertThat(reuse.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemCode(reuse)).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void requestValidation() {
        ResponseEntity<Map> noKey = postIdempotent(as(merchant), "/api/v1/payments",
                card(1_000, "tok_visa", CaptureMode.AUTOMATIC), null, Map.class);
        assertThat(noKey.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(problemCode(noKey)).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");

        ResponseEntity<Map> zero = postIdempotent(as(merchant), "/api/v1/payments",
                card(0, "tok_visa", CaptureMode.AUTOMATIC), newKey(), Map.class);
        assertThat(zero.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(problemCode(zero)).isEqualTo("VALIDATION_FAILED");
        assertThat((Map<String, Object>) zero.getBody().get("fieldErrors")).containsKey("amountMinor");

        ResponseEntity<Map> jpy = postIdempotent(as(merchant), "/api/v1/payments",
                new CreatePaymentRequest(null, customer, null, 100, "JPY", PaymentMethod.CARD, "tok_visa", null),
                newKey(), Map.class);
        assertThat(jpy.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemCode(jpy)).isEqualTo("UNSUPPORTED_CURRENCY");
    }

    @Test
    void merchantsAreIsolatedFromEachOther() {
        PaymentResponse payment = create(card(1_000, "tok_visa", CaptureMode.AUTOMATIC));
        MerchantCredentials other = fixtures.merchant(290);

        assertThat(as(other).getForEntity("/api/v1/payments/" + payment.id(), Map.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(as(other).postForEntity("/api/v1/payments/" + payment.id() + "/refunds", null, Map.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ResponseEntity<Map> impersonation = postIdempotent(as(other), "/api/v1/payments",
                new CreatePaymentRequest(merchant.id(), customer, null, 100, "USD", PaymentMethod.CARD, "tok_visa", null),
                newKey(), Map.class);
        assertThat(impersonation.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void adminMustNameMerchantAndSuspendedMerchantsCannotCharge() {
        ResponseEntity<Map> adminNoMerchant = postIdempotent(asAdmin(), "/api/v1/payments",
                card(100, "tok_visa", CaptureMode.AUTOMATIC), newKey(), Map.class);
        assertThat(adminNoMerchant.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(problemCode(adminNoMerchant)).isEqualTo("MERCHANT_ID_REQUIRED");

        create(card(100, "tok_visa", CaptureMode.AUTOMATIC)); // warms the merchant cache
        merchantService.update(merchant.id(), null, MerchantStatus.SUSPENDED);
        ResponseEntity<Map> suspended = postIdempotent(as(merchant), "/api/v1/payments",
                card(100, "tok_visa", CaptureMode.AUTOMATIC), newKey(), Map.class);
        assertThat(suspended.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(problemCode(suspended)).isEqualTo("MERCHANT_INACTIVE");
    }
}
