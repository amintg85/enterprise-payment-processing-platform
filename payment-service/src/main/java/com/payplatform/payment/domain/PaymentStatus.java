package com.payplatform.payment.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Payment lifecycle:
 * <pre>
 * CREATED ──► AUTHORIZED ──► CAPTURED ──► PARTIALLY_REFUNDED ──► REFUNDED
 *    │            │              └──────────────────────────────►┘
 *    └► FAILED    ├► VOIDED
 *                 └► FAILED (automatic capture failed)
 * </pre>
 */
public enum PaymentStatus {
    CREATED,
    AUTHORIZED,
    CAPTURED,
    PARTIALLY_REFUNDED,
    REFUNDED,
    VOIDED,
    FAILED;

    private Set<PaymentStatus> allowedNext() {
        return switch (this) {
            case CREATED -> EnumSet.of(AUTHORIZED, FAILED);
            case AUTHORIZED -> EnumSet.of(CAPTURED, VOIDED, FAILED);
            case CAPTURED, PARTIALLY_REFUNDED -> EnumSet.of(PARTIALLY_REFUNDED, REFUNDED);
            case REFUNDED, VOIDED, FAILED -> EnumSet.noneOf(PaymentStatus.class);
        };
    }

    public boolean canTransitionTo(PaymentStatus next) {
        return allowedNext().contains(next);
    }

    public boolean isRefundable() {
        return this == CAPTURED || this == PARTIALLY_REFUNDED;
    }

    public boolean isTerminal() {
        return allowedNext().isEmpty();
    }
}
