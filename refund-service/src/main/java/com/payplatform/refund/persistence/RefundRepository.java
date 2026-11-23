package com.payplatform.refund.persistence;

import com.payplatform.refund.domain.Refund;
import com.payplatform.refund.domain.RefundStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    List<Refund> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);

    Optional<Refund> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);

    @Query("select coalesce(sum(r.amountMinor), 0) from Refund r where r.paymentId = :paymentId and r.status = :status")
    long sumByPaymentAndStatus(@Param("paymentId") UUID paymentId, @Param("status") RefundStatus status);
}
