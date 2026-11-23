package com.payplatform.payment.service;

import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.PaymentMethod;

import java.util.UUID;

public record CreatePaymentCommand(
        UUID merchantId,
        String customerId,
        UUID orderId,
        long amountMinor,
        String currency,
        PaymentMethod method,
        CaptureMode captureMode,
        String paymentToken,
        String idempotencyKey) {
}
