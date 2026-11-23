package com.payplatform.payment.service;

import com.payplatform.core.events.PlatformTopics;
import com.payplatform.core.outbox.OutboxWriter;
import com.payplatform.payment.domain.Payment;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds payment event payloads and appends them to the outbox (inside the caller's transaction).
 */
@Component
public class PaymentEvents {

    private final OutboxWriter outbox;

    public PaymentEvents(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    public void publish(String eventType, Payment payment) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("paymentId", payment.getId());
        data.put("orderId", payment.getOrderId());
        data.put("customerId", payment.getCustomerId());
        data.put("status", payment.getStatus());
        data.put("method", payment.getMethod());
        data.put("amountMinor", payment.getAmountMinor());
        data.put("capturedAmountMinor", payment.getCapturedAmountMinor());
        data.put("refundedAmountMinor", payment.getRefundedAmountMinor());
        data.put("feeMinor", payment.getFeeMinor());
        data.put("currency", payment.getCurrency());
        data.put("failureCode", payment.getFailureCode());
        outbox.append(PlatformTopics.PAYMENTS, "PAYMENT", payment.getId().toString(), eventType,
                payment.getMerchantId(), data);
    }
}
