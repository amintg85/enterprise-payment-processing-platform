package com.payplatform.order.pricing;

import com.payplatform.core.money.MoneyMath;
import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.TaxCategory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure, deterministic order pricing. All amounts are integer minor units.
 *
 * <ol>
 *   <li>Line gross = unit price x quantity; subtotal = sum of line gross.</li>
 *   <li>Coupon discount is computed on the subtotal (percent: half-up rounding; fixed: capped at
 *       the subtotal). It is zero if the subtotal is below the coupon's minimum order amount.</li>
 *   <li>The discount is allocated to lines proportionally to line gross using the
 *       largest-remainder method, so line discounts always sum to the order discount.</li>
 *   <li>Tax is computed per line on (gross - line discount) at the line's category rate,
 *       rounded half-up, and summed. Tax is therefore always charged on the discounted price.</li>
 *   <li>Total = subtotal - discount + tax.</li>
 * </ol>
 */
public final class PricingCalculator {

    private PricingCalculator() {
    }

    public record LineInput(String key, long unitPriceMinor, int quantity, TaxCategory taxCategory) {
        public LineInput {
            if (unitPriceMinor < 0) {
                throw new IllegalArgumentException("unit price must be >= 0");
            }
            if (quantity <= 0) {
                throw new IllegalArgumentException("quantity must be > 0");
            }
        }
    }

    public record CouponTerms(CouponType type, long value, long minOrderMinor) {
    }

    public record LinePricing(String key, long grossMinor, long discountMinor, long taxMinor, long totalMinor) {
    }

    public record PricingResult(long subtotalMinor, long discountMinor, long taxMinor, long totalMinor,
                                List<LinePricing> lines, boolean couponApplied) {
    }

    public static PricingResult price(List<LineInput> lines, CouponTerms coupon, Map<TaxCategory, Integer> taxRatesBps) {
        long[] gross = new long[lines.size()];
        long subtotal = 0;
        for (int i = 0; i < lines.size(); i++) {
            LineInput line = lines.get(i);
            gross[i] = Math.multiplyExact(line.unitPriceMinor(), (long) line.quantity());
            subtotal = Math.addExact(subtotal, gross[i]);
        }

        long discount = discountFor(coupon, subtotal);
        long[] lineDiscounts = MoneyMath.allocate(discount, gross);

        List<LinePricing> priced = new ArrayList<>(lines.size());
        long tax = 0;
        for (int i = 0; i < lines.size(); i++) {
            LineInput line = lines.get(i);
            Integer rate = taxRatesBps.get(line.taxCategory());
            if (rate == null) {
                throw new MissingTaxRateException(line.taxCategory());
            }
            long taxable = gross[i] - lineDiscounts[i];
            long lineTax = MoneyMath.basisPoints(gross[i], rate);
            tax = Math.addExact(tax, lineTax);
            priced.add(new LinePricing(line.key(), gross[i], lineDiscounts[i], lineTax, taxable + lineTax));
        }
        long total = subtotal - discount + tax;
        return new PricingResult(subtotal, discount, tax, total, priced, coupon != null && discount > 0);
    }

    static long discountFor(CouponTerms coupon, long subtotal) {
        if (coupon == null || subtotal == 0 || subtotal < coupon.minOrderMinor()) {
            return 0;
        }
        long discount = switch (coupon.type()) {
            case PERCENT -> MoneyMath.basisPoints(subtotal, coupon.value());
            case FIXED_AMOUNT -> coupon.value();
        };
        return Math.min(discount, subtotal);
    }

    public static class MissingTaxRateException extends RuntimeException {
        private final TaxCategory category;

        public MissingTaxRateException(TaxCategory category) {
            super("No tax rate configured for category " + category);
            this.category = category;
        }

        public TaxCategory category() {
            return category;
        }
    }
}
