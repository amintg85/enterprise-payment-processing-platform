package com.payplatform.payment.service;

import com.payplatform.core.error.PlatformException;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.domain.PaymentAttempt;
import com.payplatform.payment.persistence.PaymentAttemptRepository;
import com.payplatform.payment.persistence.PaymentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class PaymentQueryService {

    private final PaymentRepository payments;
    private final PaymentAttemptRepository attempts;

    public PaymentQueryService(PaymentRepository payments, PaymentAttemptRepository attempts) {
        this.payments = payments;
        this.attempts = attempts;
    }

    public Payment get(UUID paymentId, UUID merchantScope) {
        Payment payment = payments.findById(paymentId).orElseThrow(() -> PlatformException.notFound("Payment", paymentId));
        CurrentActor.checkOwnership(merchantScope, payment.getMerchantId(), "Payment", paymentId);
        return payment;
    }

    public PaymentSnapshot snapshot(UUID paymentId, UUID merchantScope) {
        return PaymentSnapshot.of(get(paymentId, merchantScope));
    }

    public List<PaymentAttempt> attempts(UUID paymentId, UUID merchantScope) {
        get(paymentId, merchantScope);
        return attempts.findByPaymentIdOrderByCreatedAtAsc(paymentId);
    }

    public Page<Payment> search(PaymentSearchCriteria criteria, Pageable pageable) {
        return payments.findAll(criteria.toSpecification(), pageable);
    }
}
