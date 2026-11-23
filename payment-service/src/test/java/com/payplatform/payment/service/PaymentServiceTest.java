package com.payplatform.payment.service;

import com.payplatform.core.error.PlatformException;
import com.payplatform.core.merchant.MerchantDirectory;
import com.payplatform.core.merchant.MerchantSnapshot;
import com.payplatform.core.merchant.MerchantStatus;
import com.payplatform.core.support.BackoffPolicy;
import com.payplatform.core.support.RetryExecutor;
import com.payplatform.ledger.domain.InsufficientFundsException;
import com.payplatform.ledger.service.AccountQueryService;
import com.payplatform.payment.config.PaymentProperties;
import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.domain.PaymentAttempt;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.integration.PaymentProcessorGateway;
import com.payplatform.payment.integration.ProcessorResponse;
import com.payplatform.payment.integration.ProcessorUnavailableException;
import com.payplatform.payment.persistence.PaymentRepository;
import com.payplatform.payment.service.PaymentTransactions.AuthorizationOutcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private final UUID merchantId = UUID.randomUUID();
    private PaymentTransactions tx;
    private PaymentRepository payments;
    private PaymentProcessorGateway processor;
    private AccountQueryService accounts;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        tx = mock(PaymentTransactions.class);
        payments = mock(PaymentRepository.class);
        processor = mock(PaymentProcessorGateway.class);
        accounts = mock(AccountQueryService.class);
        MerchantDirectory merchants = mock(MerchantDirectory.class);
        when(merchants.get(merchantId)).thenReturn(new MerchantSnapshot(merchantId, "m", MerchantStatus.ACTIVE, 290));
        RetryExecutor retry = new RetryExecutor(3, new BackoffPolicy(Duration.ZERO, 1.0, Duration.ZERO, 0),
                e -> e instanceof ProcessorUnavailableException, d -> { });
        service = new PaymentService(tx, payments, processor, retry, merchants, accounts, new PaymentProperties(),
                new SimpleMeterRegistry(), CLOCK);
        when(payments.findByMerchantIdAndIdempotencyKey(any(), any())).thenReturn(Optional.empty());
        when(tx.insert(any())).thenAnswer(inv -> newPayment(inv.getArgument(0)));
        when(tx.applyAuthorization(any(), any())).thenAnswer(inv -> mock(Payment.class));
    }

    private Payment newPayment(CreatePaymentCommand c) {
        return new Payment(c.merchantId(), c.customerId(), null, c.amountMinor(), c.currency(), c.method(),
                c.captureMode(), c.paymentToken(), c.idempotencyKey(), CLOCK.instant());
    }

    private CreatePaymentCommand card(String token, CaptureMode mode) {
        return new CreatePaymentCommand(merchantId, "cus", null, 1000, "USD", PaymentMethod.CARD, mode, token, "key-1");
    }

    private AuthorizationOutcome capturedOutcome() {
        ArgumentCaptor<AuthorizationOutcome> captor = ArgumentCaptor.forClass(AuthorizationOutcome.class);
        verify(tx).applyAuthorization(any(), captor.capture());
        return captor.getValue();
    }

    @Test
    void transientFailuresAreRetriedAndEveryAttemptIsRecorded() {
        when(processor.authorize(anyString(), eq("tok_visa"), anyLong(), anyString()))
                .thenThrow(new ProcessorUnavailableException("503"))
                .thenThrow(new ProcessorUnavailableException("503"))
                .thenReturn(ProcessorResponse.approved("auth_1"));

        service.create(card("tok_visa", CaptureMode.MANUAL));

        AuthorizationOutcome outcome = capturedOutcome();
        assertThat(outcome.response().approved()).isTrue();
        assertThat(outcome.attempts()).extracting(PaymentAttempt::getOutcome).containsExactly(
                PaymentAttempt.Outcome.ERROR, PaymentAttempt.Outcome.ERROR, PaymentAttempt.Outcome.SUCCEEDED);
        assertThat(outcome.attempts()).extracting(PaymentAttempt::getAttemptNumber).containsExactly(1, 2, 3);
        verify(tx, never()).capture(any(), any(), any());
    }

    @Test
    void processorOutageFailsThePaymentAfterMaxAttempts() {
        when(processor.authorize(anyString(), anyString(), anyLong(), anyString()))
                .thenThrow(new ProcessorUnavailableException("timeout"));

        service.create(card("tok_unavailable", CaptureMode.AUTOMATIC));

        verify(processor, times(3)).authorize(anyString(), anyString(), anyLong(), anyString());
        AuthorizationOutcome outcome = capturedOutcome();
        assertThat(outcome.failureCode()).isEqualTo("PROCESSOR_UNAVAILABLE");
        assertThat(outcome.attempts()).hasSize(3);
    }

    @Test
    void declinesAreNotRetried() {
        when(processor.authorize(anyString(), anyString(), anyLong(), anyString()))
                .thenReturn(ProcessorResponse.declined("card_declined", "declined"));

        service.create(card("tok_decline", CaptureMode.AUTOMATIC));

        verify(processor, times(1)).authorize(anyString(), anyString(), anyLong(), anyString());
        assertThat(capturedOutcome().failureCode()).isEqualTo("CARD_DECLINED");
    }

    @Test
    void walletPaymentWithInsufficientBalanceIsDeclinedWithoutCallingProcessor() {
        when(accounts.balanceOf(any())).thenReturn(999L);
        service.create(new CreatePaymentCommand(merchantId, "cus", null, 1000, "USD", PaymentMethod.WALLET,
                CaptureMode.AUTOMATIC, null, "k"));
        assertThat(capturedOutcome().failureCode()).isEqualTo("INSUFFICIENT_FUNDS");
        verify(processor, never()).authorize(any(), any(), anyLong(), any());
    }

    @Test
    void automaticCaptureThatLosesTheBalanceRaceFailsThePayment() {
        when(accounts.balanceOf(any())).thenReturn(5000L);
        Payment authorized = newPayment(new CreatePaymentCommand(merchantId, "cus", null, 1000, "USD",
                PaymentMethod.WALLET, CaptureMode.AUTOMATIC, null, "k"));
        authorized.markAuthorized("wallet", CLOCK.instant());
        when(tx.applyAuthorization(any(), any())).thenReturn(authorized);
        when(tx.capture(any(), any(), any())).thenThrow(new InsufficientFundsException(UUID.randomUUID(), 0, 1000));
        when(tx.markFailed(any(), any(), any(), any())).thenAnswer(inv -> {
            authorized.markFailed(inv.getArgument(1), inv.getArgument(2), CLOCK.instant());
            return authorized;
        });

        Payment result = service.create(new CreatePaymentCommand(merchantId, "cus", null, 1000, "USD", PaymentMethod.WALLET,
                CaptureMode.AUTOMATIC, null, "k"));

        verify(tx).markFailed(eq(authorized.getId()), eq("INSUFFICIENT_FUNDS"), anyString(),
                eq(PaymentAttempt.Operation.CAPTURE));
        assertThat(result.getStatus()).isEqualTo(com.payplatform.payment.domain.PaymentStatus.FAILED);
    }

    @Test
    void existingPaymentForIdempotencyKeyIsReturnedWithoutSideEffects() {
        Payment existing = newPayment(card("tok_visa", CaptureMode.AUTOMATIC));
        when(payments.findByMerchantIdAndIdempotencyKey(merchantId, "key-1")).thenReturn(Optional.of(existing));

        assertThat(service.create(card("tok_visa", CaptureMode.AUTOMATIC))).isSameAs(existing);
        verify(tx, never()).insert(any());
        verify(processor, never()).authorize(any(), any(), anyLong(), any());
    }

    @Test
    void rejectsInvalidCommands() {
        assertThatThrownBy(() -> service.create(new CreatePaymentCommand(merchantId, "c", null, 100, "JPY",
                PaymentMethod.CARD, CaptureMode.AUTOMATIC, "tok", "k")))
                .isInstanceOf(PlatformException.class).hasMessageContaining("not supported");
        assertThatThrownBy(() -> service.create(new CreatePaymentCommand(merchantId, "c", null, 100, "USD",
                PaymentMethod.WALLET, CaptureMode.MANUAL, null, "k")))
                .isInstanceOf(PlatformException.class).hasMessageContaining("AUTOMATIC");
        assertThatThrownBy(() -> service.create(new CreatePaymentCommand(merchantId, "c", null, 100, "USD",
                PaymentMethod.CARD, CaptureMode.AUTOMATIC, " ", "k")))
                .isInstanceOf(PlatformException.class).hasMessageContaining("paymentToken");
    }
}
