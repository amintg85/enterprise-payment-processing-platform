package com.payplatform.payment.api;

import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.domain.PaymentAttempt;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record CreatePaymentRequest(
            UUID merchantId,
            @NotBlank @Size(max = 100) String customerId,
            UUID orderId,
            @Positive long amountMinor,
            @NotBlank @Size(min = 3, max = 3) String currency,
            @NotNull PaymentMethod method,
            @Size(max = 100) String paymentToken,
            CaptureMode captureMode) {
    }

    public record CaptureRequest(@Positive Long amountMinor) {
    }

    public record PaymentResponse(
            UUID id,
            UUID merchantId,
            String customerId,
            UUID orderId,
            long amountMinor,
            String currency,
            PaymentMethod method,
            CaptureMode captureMode,
            PaymentStatus status,
            long capturedAmountMinor,
            long refundedAmountMinor,
            long feeMinor,
            String failureCode,
            String failureMessage,
            Instant createdAt,
            Instant updatedAt) {

        public static PaymentResponse from(Payment p) {
            return new PaymentResponse(p.getId(), p.getMerchantId(), p.getCustomerId(), p.getOrderId(),
                    p.getAmountMinor(), p.getCurrency(), p.getMethod(), p.getCaptureMode(), p.getStatus(),
                    p.getCapturedAmountMinor(), p.getRefundedAmountMinor(), p.getFeeMinor(), p.getFailureCode(),
                    p.getFailureMessage(), p.getCreatedAt(), p.getUpdatedAt());
        }
    }

    public record AttemptResponse(UUID id, PaymentAttempt.Operation operation, PaymentAttempt.Outcome outcome,
                                  int attemptNumber, String errorCode, String errorMessage, Instant createdAt) {
        public static AttemptResponse from(PaymentAttempt a) {
            return new AttemptResponse(a.getId(), a.getOperation(), a.getOutcome(), a.getAttemptNumber(),
                    a.getErrorCode(), a.getErrorMessage(), a.getCreatedAt());
        }
    }
}
