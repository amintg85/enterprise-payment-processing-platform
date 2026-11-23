package com.payplatform.order.service;

import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import com.payplatform.payment.service.CreatePaymentCommand;
import com.payplatform.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Checkout saga:
 * <ol>
 *   <li>{@link CheckoutTransactions#begin}: lock order, re-price, reserve stock and coupon (tx 1).</li>
 *   <li>Create and capture the payment with a deterministic idempotency key per checkout attempt
 *       (outside any transaction).</li>
 *   <li>{@link CheckoutTransactions#complete}: mark paid, or release reservations (tx 2).</li>
 * </ol>
 * If the process dies between steps 1 and 3 the order remains CHECKOUT_IN_PROGRESS with stock
 * reserved; recovering such orders is not implemented yet (see engineering-tasks).
 */
@Service
public class CheckoutService {

    private static final Logger log = LoggerFactory.getLogger(CheckoutService.class);

    public record CheckoutCommand(PaymentMethod method, String paymentToken, Long expectedTotalMinor) {
    }

    private final CheckoutTransactions tx;
    private final PaymentService payments;

    public CheckoutService(CheckoutTransactions tx, PaymentService payments) {
        this.tx = tx;
        this.payments = payments;
    }

    public OrderView checkout(UUID orderId, UUID merchantScope, CheckoutCommand command) {
        OrderView order = tx.begin(orderId, merchantScope, command.expectedTotalMinor());
        if (order.totalMinor() == 0) {
            return tx.complete(orderId, null, true, null);
        }
        String idempotencyKey = "checkout:" + orderId + ":" + order.checkoutAttempts();
        Payment payment;
        try {
            payment = payments.create(new CreatePaymentCommand(order.merchantId(), order.customerId(), orderId,
                    order.totalMinor(), order.currency(), command.method(), CaptureMode.AUTOMATIC,
                    command.paymentToken(), idempotencyKey));
        } catch (RuntimeException e) {
            log.warn("Payment for order {} failed with an exception; releasing reservations", orderId, e);
            tx.complete(orderId, null, false, "PAYMENT_ERROR");
            throw e;
        }
        boolean paid = payment.getStatus() == PaymentStatus.CAPTURED;
        return tx.complete(orderId, payment.getId(), paid, paid ? null : payment.getFailureCode());
    }
}
