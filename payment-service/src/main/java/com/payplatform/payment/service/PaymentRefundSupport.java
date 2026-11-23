package com.payplatform.payment.service;

import com.payplatform.core.security.CurrentActor;
import com.payplatform.core.error.PlatformException;
import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.persistence.PaymentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * The narrow API the refund module uses to read and update a payment. Both operations require
 * the caller's transaction: the payment row stays locked from validation until the refund
 * commits, which serializes concurrent refunds of the same payment.
 */
@Component
public class PaymentRefundSupport {

    private final PaymentTransactions tx;
    private final Clock clock;
    private final PaymentRepository payments;

    public PaymentRefundSupport(PaymentTransactions tx, Clock clock, PaymentRepository payments) {
        this.tx = tx;
        this.clock = clock;
        this.payments = payments;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentSnapshot lockForRefund(UUID paymentId, UUID merchantScope) {
        Payment payment = payments.findById(paymentId).orElseThrow(() -> PlatformException.notFound("Payment", paymentId));
        CurrentActor.checkOwnership(merchantScope, payment.getMerchantId(), "Payment", paymentId);
        return PaymentSnapshot.of(payment);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentSnapshot recordRefund(UUID paymentId, long amountMinor) {
        Payment payment = tx.lock(paymentId);
        payment.applyRefund(amountMinor, clock.instant());
        return PaymentSnapshot.of(payment);
    }
}
