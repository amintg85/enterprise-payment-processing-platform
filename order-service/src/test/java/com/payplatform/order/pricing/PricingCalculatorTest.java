package com.payplatform.order.pricing;

import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.pricing.PricingCalculator.CouponTerms;
import com.payplatform.order.pricing.PricingCalculator.LineInput;
import com.payplatform.order.pricing.PricingCalculator.LinePricing;
import com.payplatform.order.pricing.PricingCalculator.PricingResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PricingCalculatorTest {

    private static final Map<TaxCategory, Integer> CA = Map.of(
            TaxCategory.STANDARD, 725, TaxCategory.REDUCED, 725, TaxCategory.EXEMPT, 0);
    private static final Map<TaxCategory, Integer> DE = Map.of(
            TaxCategory.STANDARD, 1900, TaxCategory.REDUCED, 700, TaxCategory.EXEMPT, 0);

    @Test
    void noCouponTaxPerLine() {
        PricingResult r = PricingCalculator.price(List.of(
                new LineInput("a", 1999, 2, TaxCategory.STANDARD),
                new LineInput("b", 500, 1, TaxCategory.EXEMPT)), null, CA);
        // a: 3998 * 7.25% = 289.855 -> 290 ; b exempt
        assertThat(r.subtotalMinor()).isEqualTo(4498);
        assertThat(r.discountMinor()).isZero();
        assertThat(r.taxMinor()).isEqualTo(290);
        assertThat(r.totalMinor()).isEqualTo(4788);
        assertThat(r.couponApplied()).isFalse();
    }

    @Test
    void percentCouponIsAllocatedProportionallyAndTaxedAfterDiscount() {
        PricingResult r = PricingCalculator.price(List.of(
                new LineInput("food", 1000, 3, TaxCategory.REDUCED),
                new LineInput("tool", 7000, 1, TaxCategory.STANDARD)),
                new CouponTerms(CouponType.PERCENT, 1500, 0), DE);
        // subtotal 10000, discount 1500, allocated 450 / 1050
        assertThat(r.discountMinor()).isEqualTo(1500);
        LinePricing food = r.lines().get(0);
        LinePricing tool = r.lines().get(1);
        assertThat(food.discountMinor()).isEqualTo(450);
        assertThat(tool.discountMinor()).isEqualTo(1050);
        // food: 2550 * 7% = 178.5 -> 179 ; tool: 5950 * 19% = 1130.5 -> 1131
        assertThat(food.taxMinor()).isEqualTo(179);
        assertThat(tool.taxMinor()).isEqualTo(1131);
        assertThat(r.taxMinor()).isEqualTo(1310);
        assertThat(r.totalMinor()).isEqualTo(10000 - 1500 + 1310);
        assertThat(food.totalMinor() + tool.totalMinor()).isEqualTo(r.totalMinor());
    }

    @Test
    void lineDiscountsAlwaysSumToOrderDiscount() {
        PricingResult r = PricingCalculator.price(List.of(
                new LineInput("a", 333, 1, TaxCategory.STANDARD),
                new LineInput("b", 333, 1, TaxCategory.STANDARD),
                new LineInput("c", 334, 1, TaxCategory.STANDARD)),
                new CouponTerms(CouponType.FIXED_AMOUNT, 100, 0), CA);
        assertThat(r.lines().stream().mapToLong(LinePricing::discountMinor).sum()).isEqualTo(100);
    }

    @Test
    void fixedCouponIsCappedAtSubtotal() {
        PricingResult r = PricingCalculator.price(List.of(new LineInput("a", 300, 1, TaxCategory.STANDARD)),
                new CouponTerms(CouponType.FIXED_AMOUNT, 1000, 0), CA);
        assertThat(r.discountMinor()).isEqualTo(300);
        assertThat(r.taxMinor()).isZero();
        assertThat(r.totalMinor()).isZero();
    }

    @Test
    void couponBelowMinimumOrderGivesNoDiscount() {
        PricingResult r = PricingCalculator.price(List.of(new LineInput("a", 4999, 1, TaxCategory.EXEMPT)),
                new CouponTerms(CouponType.PERCENT, 1000, 5000), CA);
        assertThat(r.discountMinor()).isZero();
        assertThat(r.couponApplied()).isFalse();
    }

    @Test
    void emptyOrderPricesToZero() {
        PricingResult r = PricingCalculator.price(List.of(), new CouponTerms(CouponType.PERCENT, 1000, 0), CA);
        assertThat(r.totalMinor()).isZero();
        assertThat(r.lines()).isEmpty();
    }

    @Test
    void missingTaxRateIsAnError() {
        assertThatThrownBy(() -> PricingCalculator.price(List.of(new LineInput("a", 100, 1, TaxCategory.REDUCED)),
                null, Map.of(TaxCategory.STANDARD, 500)))
                .isInstanceOf(PricingCalculator.MissingTaxRateException.class);
    }

    @Test
    void rejectsInvalidLines() {
        assertThatThrownBy(() -> new LineInput("a", -1, 1, TaxCategory.STANDARD)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LineInput("a", 1, 0, TaxCategory.STANDARD)).isInstanceOf(IllegalArgumentException.class);
    }
}
