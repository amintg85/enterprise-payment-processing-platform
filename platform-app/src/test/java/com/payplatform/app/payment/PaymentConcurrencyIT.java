package com.payplatform.app.payment;

import com.payplatform.app.support.Concurrency;
import com.payplatform.app.support.Concurrency.Outcome;
import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import com.payplatform.core.error.PlatformException;
import com.payplatform.ledger.service.AccountKey;
import com.payplatform.ledger.service.JournalRequest;
import com.payplatform.ledger.service.LedgerIntegrityService;
import com.payplatform.ledger.service.LedgerService;
import com.payplatform.ledger.service.Posting;
import com.payplatform.payment.api.PaymentDtos.CreatePaymentRequest;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentConcurrencyIT extends IntegrationTestBase {

    @Autowired
    private LedgerService ledger;

    @Autowired
    private LedgerIntegrityService ledgerIntegrity;

    @Test
    void concurrentRequestsWithSameIdempotencyKeyCreateExactlyOnePayment() {
        MerchantCredentials merchant = fixtures.merchant(290);
        String key = newKey();
        CreatePaymentRequest request = new CreatePaymentRequest(null, fixtures.customer(), null, 7_500, "USD",
                PaymentMethod.CARD, "tok_slow", CaptureMode.AUTOMATIC);

        // Read bodies as maps: 201 carries a payment, 409 carries a problem detail.
        List<Outcome<ResponseEntity<Map>>> outcomes = Concurrency.runConcurrently(10,
                i -> () -> postIdempotent(as(merchant), "/api/v1/payments", request, key, Map.class));

        assertThat(outcomes).allMatch(Outcome::succeeded);
        Set<HttpStatus> statuses = outcomes.stream().map(o -> HttpStatus.valueOf(o.value().getStatusCode().value()))
                .collect(Collectors.toSet());
        assertThat(statuses).isSubsetOf(HttpStatus.CREATED, HttpStatus.CONFLICT).contains(HttpStatus.CREATED);
        assertThat(outcomes).map(Outcome::value).filteredOn(r -> r.getStatusCode().value() == 409)
                .allMatch(r -> "IDEMPOTENCY_REQUEST_IN_PROGRESS".equals(problemCode(r)));
        Set<UUID> ids = outcomes.stream().map(Outcome::value)
                .filter(r -> r.getStatusCode().value() == 201)
                .map(r -> UUID.fromString((String) r.getBody().get("id"))).collect(Collectors.toSet());
        assertThat(ids).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE merchant_id = ?", Integer.class,
                merchant.id())).isEqualTo(1);

        // A client that received 409 retries later and gets the original result.
        ResponseEntity<PaymentResponse> retry = postIdempotent(as(merchant), "/api/v1/payments", request, key,
                PaymentResponse.class);
        assertThat(retry.getBody().id()).isEqualTo(ids.iterator().next());
        assertThat(fixtures.balance(AccountKey.merchant(merchant.id(), "USD"))).isEqualTo(7_500 - 218);
    }

    @Test
    void concurrentWalletPaymentsCannotOverdrawTheWallet() {
        MerchantCredentials merchant = fixtures.merchant(0);
        String customer = fixtures.customer();
        fixtures.topUpWallet(customer, 10_000);

        List<Outcome<ResponseEntity<PaymentResponse>>> outcomes = Concurrency.runConcurrently(10,
                i -> () -> postIdempotent(as(merchant), "/api/v1/payments",
                        new CreatePaymentRequest(null, customer, null, 2_000, "USD", PaymentMethod.WALLET, null, null),
                        newKey(), PaymentResponse.class));

        List<PaymentResponse> payments = outcomes.stream().map(o -> o.value().getBody()).toList();
        assertThat(payments).filteredOn(p -> p.status() == PaymentStatus.CAPTURED).hasSize(5);
        assertThat(payments).filteredOn(p -> p.status() == PaymentStatus.FAILED)
                .hasSize(5).allMatch(p -> "INSUFFICIENT_FUNDS".equals(p.failureCode()));
        assertThat(fixtures.balance(AccountKey.customerWallet(customer, "USD"))).isZero();
        assertThat(fixtures.balance(AccountKey.merchant(merchant.id(), "USD"))).isEqualTo(10_000);
    }

    @Test
    void opposingConcurrentTransfersCauseNoLostUpdatesOrDeadlocks() {
        String alice = fixtures.customer();
        String bob = fixtures.customer();
        fixtures.topUpWallet(alice, 1_000_000);
        fixtures.topUpWallet(bob, 1_000_000);
        AccountKey a = AccountKey.customerWallet(alice, "USD");
        AccountKey b = AccountKey.customerWallet(bob, "USD");

        // Even threads move A->B, odd threads B->A: without a global lock order this deadlocks.
        List<Outcome<Object>> outcomes = Concurrency.runConcurrently(40, i -> () -> ledger.post(new JournalRequest(
                "TEST_TRANSFER", UUID.randomUUID().toString(), "USD", "transfer", i % 2 == 0
                ? List.of(Posting.debit(a, 100 + i), Posting.credit(b, 100 + i))
                : List.of(Posting.debit(b, 100 + i), Posting.credit(a, 100 + i)))));

        assertThat(outcomes).allMatch(Outcome::succeeded);
        long expectedA = 1_000_000;
        for (int i = 0; i < 40; i++) {
            expectedA += i % 2 == 0 ? -(100 + i) : (100 + i);
        }
        assertThat(fixtures.balance(a)).isEqualTo(expectedA);
        assertThat(fixtures.balance(a) + fixtures.balance(b)).isEqualTo(2_000_000);
        assertThat(ledgerIntegrity.verify()).isEmpty();
    }

    @Test
    void journalReferenceCanBePostedOnlyOnceUnderConcurrency() {
        String customer = fixtures.customer();
        String reference = UUID.randomUUID().toString();
        AccountKey wallet = AccountKey.customerWallet(customer, "USD");

        List<Outcome<Object>> outcomes = Concurrency.runConcurrently(8, i -> () -> ledger.post(new JournalRequest(
                "TEST_DUPLICATE", reference, "USD", "dup", List.of(
                Posting.debit(AccountKey.clearing("USD"), 500), Posting.credit(wallet, 500)))));

        assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(1);
        assertThat(outcomes).filteredOn(o -> !o.succeeded())
                .allMatch(o -> o.error() instanceof PlatformException p && p.code().equals("JOURNAL_ALREADY_POSTED"));
        assertThat(fixtures.balance(wallet)).isEqualTo(500);
    }
}
