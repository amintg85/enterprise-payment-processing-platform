package com.payplatform.payment.domain;

import com.payplatform.core.error.PlatformException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private Payment captured(long amount, long captured) {
        Payment p = new Payment(UUID.randomUUID(), "cus", null, amount, "USD", PaymentMethod.CARD,
                CaptureMode.MANUAL, "tok_visa", "k", NOW);
        p.markAuthorized("auth_1", NOW);
        p.markCaptured(captured, 0, NOW);
        return p;
    }

    @Test
    void partialRefundsAccumulateUntilFullyRefunded() {
        Payment p = captured(1000, 1000);
        p.applyRefund(300, NOW);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
        assertThat(p.refundableAmountMinor()).isEqualTo(700);
        p.applyRefund(700, NOW);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(p.refundableAmountMinor()).isZero();
    }

    @Test
    void refundIsBoundedByCapturedNotAuthorizedAmount() {
        Payment p = captured(1000, 600);
        assertThatThrownBy(() -> p.applyRefund(601, NOW))
                .isInstanceOf(PlatformException.class)
                .extracting(e -> ((PlatformException) e).code()).isEqualTo("REFUND_EXCEEDS_CAPTURED");
    }

    @Test
    void cannotRefundUncapturedOrFullyRefundedPayment() {
        Payment p = new Payment(UUID.randomUUID(), "cus", null, 1000, "USD", PaymentMethod.CARD,
                CaptureMode.MANUAL, "tok", null, NOW);
        p.markAuthorized("a", NOW);
        assertThatThrownBy(() -> p.applyRefund(1, NOW)).isInstanceOf(PlatformException.class);
        Payment full = captured(500, 500);
        full.applyRefund(500, NOW);
        assertThatThrownBy(() -> full.applyRefund(1, NOW)).isInstanceOf(PlatformException.class);
    }

    @Test
    void captureAmountMustNotExceedAuthorization() {
        Payment p = new Payment(UUID.randomUUID(), "cus", null, 1000, "USD", PaymentMethod.CARD,
                CaptureMode.MANUAL, "tok", null, NOW);
        p.markAuthorized("a", NOW);
        assertThatThrownBy(() -> p.markCaptured(1001, 0, NOW)).isInstanceOf(PlatformException.class);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.AUTHORIZED);
    }

    @Test
    void stateMachineRejectsIllegalTransitions() {
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.CAPTURED)).isFalse();
        assertThat(PaymentStatus.VOIDED.canTransitionTo(PaymentStatus.CAPTURED)).isFalse();
        assertThat(PaymentStatus.FAILED.isTerminal()).isTrue();
        assertThat(PaymentStatus.CAPTURED.isRefundable()).isTrue();
        Payment p = captured(100, 100);
        assertThatThrownBy(() -> p.markVoided(NOW))
                .isInstanceOf(PlatformException.class).hasMessageContaining("CAPTURED");
    }
}
