package com.payplatform.payment.persistence;

import com.payplatform.payment.domain.PaymentAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, UUID> {

    List<PaymentAttempt> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);

    int countByPaymentIdAndOperation(UUID paymentId, PaymentAttempt.Operation operation);
}
