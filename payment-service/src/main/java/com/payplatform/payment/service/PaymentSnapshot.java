package com.payplatform.payment.service;

import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;

import java.util.UUID;

/**
 * Read-only view of a payment handed to other modules, so they never hold or mutate the entity.
 */
public record PaymentSnapshot(
        UUID id,
        UUID merchantId,
        String customerId,
        UUID orderId,
        long amountMinor,
        String currency,
        PaymentMethod method,
        PaymentStatus status,
        long capturedAmountMinor,
        long refundedAmountMinor,
        long feeMinor,
        String paymentToken,
        String processorReference,
        String failureCode) {

    public static PaymentSnapshot of(Payment p) {
        return new PaymentSnapshot(p.getId(), p.getMerchantId(), p.getCustomerId(), p.getOrderId(), p.getAmountMinor(),
                p.getCurrency(), p.getMethod(), p.getStatus(), p.getCapturedAmountMinor(), p.getRefundedAmountMinor(),
                p.getFeeMinor(), p.getPaymentToken(), p.getProcessorReference(), p.getFailureCode());
    }

    public long refundableAmountMinor() {
        return status.isRefundable() ? capturedAmountMinor - refundedAmountMinor : 0;
    }
}
