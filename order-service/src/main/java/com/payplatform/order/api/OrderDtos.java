package com.payplatform.order.api;

import com.payplatform.order.domain.Coupon;
import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.Product;
import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.domain.TaxRate;
import com.payplatform.payment.domain.PaymentMethod;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class OrderDtos {

    /** Upper bound that keeps price x quantity (max 1000) far from long overflow. */
    static final long MAX_UNIT_PRICE_MINOR = 1_000_000_000L;

    private OrderDtos() {
    }

    public record CreateOrderRequest(UUID merchantId,
                                     @NotBlank @Size(max = 100) String customerId,
                                     @NotBlank @Size(min = 3, max = 3) String currency,
                                     @NotBlank @Size(max = 20) String taxRegion) {
    }

    public record AddItemRequest(@NotNull UUID productId, @Min(1) @Max(1000) int quantity) {
    }

    public record ApplyCouponRequest(@NotBlank @Size(max = 50) String code) {
    }

    public record CheckoutRequest(@NotNull PaymentMethod paymentMethod,
                                  @Size(max = 100) String paymentToken,
                                  @PositiveOrZero Long expectedTotalMinor) {
    }

    public record CreateProductRequest(UUID merchantId,
                                       @NotBlank @Size(max = 64) String sku,
                                       @NotBlank @Size(max = 200) String name,
                                       @PositiveOrZero @Max(MAX_UNIT_PRICE_MINOR) long unitPriceMinor,
                                       @NotBlank @Size(min = 3, max = 3) String currency,
                                       @NotNull TaxCategory taxCategory,
                                       @PositiveOrZero int stockQuantity) {
    }

    public record UpdateProductRequest(@Size(max = 200) String name,
                                       @PositiveOrZero @Max(MAX_UNIT_PRICE_MINOR) Long unitPriceMinor,
                                       TaxCategory taxCategory,
                                       Boolean active) {
    }

    public record StockAdjustmentRequest(int delta) {
    }

    public record ProductResponse(UUID id, UUID merchantId, String sku, String name, long unitPriceMinor,
                                  String currency, TaxCategory taxCategory, int stockQuantity, boolean active,
                                  Instant updatedAt) {
        public static ProductResponse from(Product p) {
            return new ProductResponse(p.getId(), p.getMerchantId(), p.getSku(), p.getName(), p.getUnitPriceMinor(),
                    p.getCurrency(), p.getTaxCategory(), p.getStockQuantity(), p.isActive(), p.getUpdatedAt());
        }
    }

    public record CreateCouponRequest(UUID merchantId,
                                      @NotBlank @Size(max = 50) String code,
                                      @NotNull CouponType discountType,
                                      @Positive long discountValue,
                                      @Size(min = 3, max = 3) String currency,
                                      @PositiveOrZero long minOrderMinor,
                                      @Positive Integer maxRedemptions,
                                      Instant validFrom,
                                      Instant validUntil) {
    }

    public record CouponResponse(UUID id, UUID merchantId, String code, int redemptionCount, Integer maxRedemptions,
                                 boolean active) {
        public static CouponResponse from(Coupon c) {
            return new CouponResponse(c.getId(), c.getMerchantId(), c.getCode(), c.getRedemptionCount(),
                    c.getMaxRedemptions(), c.isActive());
        }
    }

    public record TaxRateRequest(@NotBlank @Size(max = 20) String region,
                                 @NotNull TaxCategory taxCategory,
                                 @Min(0) @Max(10000) int rateBps) {
    }

    public record TaxRateResponse(String region, TaxCategory taxCategory, int rateBps) {
        public static TaxRateResponse from(TaxRate r) {
            return new TaxRateResponse(r.getRegion(), r.getTaxCategory(), r.getRateBps());
        }
    }
}
