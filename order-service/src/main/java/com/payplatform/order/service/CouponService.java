package com.payplatform.order.service;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.money.Money;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.order.domain.Coupon;
import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.CouponView;
import com.payplatform.order.persistence.CouponRepository;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class CouponService {

    public static final String CACHE = "coupons";

    private final CouponRepository coupons;
    private final CacheManager cacheManager;
    private final AuditService audit;
    private final Clock clock;

    public CouponService(CouponRepository coupons, CacheManager cacheManager, AuditService audit, Clock clock) {
        this.coupons = coupons;
        this.cacheManager = cacheManager;
        this.audit = audit;
        this.clock = clock;
    }

    public static String normalizeCode(String code) {
        return code.trim().toUpperCase();
    }

    @Transactional
    public Coupon create(UUID merchantId, String code, CouponType type, long value, String currency, long minOrderMinor,
                         Integer maxRedemptions, Instant validFrom, Instant validUntil) {
        String normalized = normalizeCode(code);
        if (coupons.findByMerchantIdAndCode(merchantId, normalized).isPresent()) {
            throw PlatformException.conflict("COUPON_EXISTS", "Coupon " + normalized + " already exists");
        }
        Coupon coupon = coupons.save(new Coupon(merchantId, normalized, type, value,
                currency == null ? null : Money.normalizeCurrency(currency), minOrderMinor, maxRedemptions,
                validFrom, validUntil, clock.instant()));
        // A "not found" result is never cached, but evict defensively in case of a stale entry.
        evict(merchantId, normalized);
        audit.record("COUPON_CREATED", "COUPON", coupon.getId(), merchantId,
                Map.of("code", normalized, "type", type, "value", value));
        return coupon;
    }

    @Transactional
    public Coupon deactivate(UUID couponId, UUID merchantScope) {
        Coupon coupon = coupons.findById(couponId).orElseThrow(() -> PlatformException.notFound("Coupon", couponId));
        CurrentActor.checkOwnership(merchantScope, coupon.getMerchantId(), "Coupon", couponId);
        coupon.deactivate(clock.instant());
        evict(coupon.getMerchantId(), coupon.getCode());
        audit.record("COUPON_DEACTIVATED", "COUPON", couponId, coupon.getMerchantId(), Map.of("code", coupon.getCode()));
        return coupon;
    }

    /**
     * Cached coupon terms by merchant and code. Absent coupons are not cached.
     */
    @Cacheable(cacheNames = CACHE, key = "#merchantId + ':' + #code", unless = "#result == null")
    @Transactional(readOnly = true)
    public Optional<CouponView> find(UUID merchantId, String code) {
        return coupons.findByMerchantIdAndCode(merchantId, code).map(Coupon::view);
    }

    /** Current redemption state, always read from the database. */
    @Transactional(readOnly = true)
    public boolean hasRedemptionsLeft(UUID couponId) {
        return coupons.findById(couponId)
                .map(c -> c.getMaxRedemptions() == null || c.getRedemptionCount() < c.getMaxRedemptions())
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public List<Coupon> list(UUID merchantId) {
        return coupons.findByMerchantIdOrderByCodeAsc(merchantId);
    }

    private void evict(UUID merchantId, String code) {
        Cache cache = cacheManager.getCache(CACHE);
        if (cache != null) {
            cache.evict(merchantId + ":" + code);
        }
    }
}
