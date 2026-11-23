package com.payplatform.order.persistence;

import com.payplatform.order.domain.Coupon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {

    Optional<Coupon> findByMerchantIdAndCode(UUID merchantId, String code);

    List<Coupon> findByMerchantIdOrderByCodeAsc(UUID merchantId);

    /**
     * Atomically consumes one redemption. Returns 0 if the coupon is inactive, expired or exhausted.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE coupons
            SET redemption_count = redemption_count + 1, version = version + 1, updated_at = :now
            WHERE id = :id
              AND active
              AND (max_redemptions IS NULL OR redemption_count < max_redemptions)
              AND (valid_from IS NULL OR valid_from <= :now)
              AND (valid_until IS NULL OR valid_until > :now)
            """, nativeQuery = true)
    int redeem(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE coupons
            SET redemption_count = redemption_count - 1, version = version + 1, updated_at = :now
            WHERE id = :id AND redemption_count > 0
            """, nativeQuery = true)
    int release(@Param("id") UUID id, @Param("now") Instant now);
}
