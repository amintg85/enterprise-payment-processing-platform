package com.payplatform.order.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.payplatform.order.pricing.PricingCalculator.CouponTerms;

import java.time.Instant;
import java.util.UUID;

/**
 * Cacheable coupon terms. The redemption count is excluded: it is changed atomically in the
 * database at checkout and must never be read from cache.
 */
public record CouponView(UUID id, UUID merchantId, String code, CouponType discountType, long discountValue,
                         String currency, long minOrderMinor, Integer maxRedemptions, Instant validFrom,
                         Instant validUntil, boolean active) {

    @JsonIgnore
    public boolean isValidAt(Instant now) {
        return active
                && (validFrom == null || !now.isBefore(validFrom))
                && (validUntil == null || now.isBefore(validUntil));
    }

    public CouponTerms terms() {
        return new CouponTerms(discountType, discountValue, minOrderMinor);
    }
}
