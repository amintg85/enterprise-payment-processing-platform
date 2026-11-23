package com.payplatform.order.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "coupons")
public class Coupon extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(nullable = false)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "discount_type", nullable = false)
    private CouponType discountType;

    @Column(name = "discount_value", nullable = false)
    private long discountValue;

    private String currency;

    @Column(name = "min_order_minor", nullable = false)
    private long minOrderMinor;

    @Column(name = "max_redemptions")
    private Integer maxRedemptions;

    @Column(name = "redemption_count", nullable = false)
    private int redemptionCount;

    @Column(name = "valid_from")
    private Instant validFrom;

    @Column(name = "valid_until")
    private Instant validUntil;

    @Column(nullable = false)
    private boolean active;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Coupon() {
    }

    public Coupon(UUID merchantId, String code, CouponType discountType, long discountValue, String currency,
                  long minOrderMinor, Integer maxRedemptions, Instant validFrom, Instant validUntil, Instant now) {
        if (discountValue <= 0) {
            throw new IllegalArgumentException("discountValue must be positive");
        }
        if (discountType == CouponType.PERCENT && discountValue > 10_000) {
            throw new IllegalArgumentException("Percent coupons are expressed in basis points (max 10000)");
        }
        if (discountType == CouponType.FIXED_AMOUNT && currency == null) {
            throw new IllegalArgumentException("Fixed-amount coupons require a currency");
        }
        if (maxRedemptions != null && maxRedemptions <= 0) {
            throw new IllegalArgumentException("maxRedemptions must be positive");
        }
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.code = code;
        this.discountType = discountType;
        this.discountValue = discountValue;
        this.currency = currency;
        this.minOrderMinor = minOrderMinor;
        this.maxRedemptions = maxRedemptions;
        this.validFrom = validFrom;
        this.validUntil = validUntil;
        this.active = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void deactivate(Instant now) {
        this.active = false;
        this.updatedAt = now;
    }

    public CouponView view() {
        return new CouponView(id, merchantId, code, discountType, discountValue, currency, minOrderMinor,
                maxRedemptions, validFrom, validUntil, active);
    }

    public UUID getId() {
        return id;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public String getCode() {
        return code;
    }

    public int getRedemptionCount() {
        return redemptionCount;
    }

    public Integer getMaxRedemptions() {
        return maxRedemptions;
    }

    public boolean isActive() {
        return active;
    }
}
