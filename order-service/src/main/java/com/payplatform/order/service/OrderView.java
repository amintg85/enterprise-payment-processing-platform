package com.payplatform.order.service;

import com.payplatform.order.domain.Order;
import com.payplatform.order.domain.OrderItem;
import com.payplatform.order.domain.OrderStatus;
import com.payplatform.order.domain.TaxCategory;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Detached representation of an order including its items. Built inside the transaction so that
 * callers never touch lazy associations outside a persistence context.
 */
public record OrderView(
        UUID id,
        UUID merchantId,
        String customerId,
        String currency,
        String taxRegion,
        OrderStatus status,
        String couponCode,
        long subtotalMinor,
        long discountMinor,
        long taxMinor,
        long totalMinor,
        UUID paymentId,
        int checkoutAttempts,
        String failureReason,
        List<Item> items,
        Instant createdAt,
        Instant updatedAt) {

    public record Item(UUID id, UUID productId, String sku, String name, long unitPriceMinor, int quantity,
                       TaxCategory taxCategory, long discountMinor, long taxMinor, long lineTotalMinor) {
        static Item from(OrderItem i) {
            return new Item(i.getId(), i.getProductId(), i.getSku(), i.getName(), i.getUnitPriceMinor(),
                    i.getQuantity(), i.getTaxCategory(), i.getDiscountMinor(), i.getTaxMinor(), i.getLineTotalMinor());
        }
    }

    public static OrderView from(Order o) {
        return new OrderView(o.getId(), o.getMerchantId(), o.getCustomerId(), o.getCurrency(), o.getTaxRegion(),
                o.getStatus(), o.getCouponCode(), o.getSubtotalMinor(), o.getDiscountMinor(), o.getTaxMinor(),
                o.getTotalMinor(), o.getPaymentId(), o.getCheckoutAttempts(), o.getFailureReason(),
                o.getItems().stream().map(Item::from).toList(), o.getCreatedAt(), o.getUpdatedAt());
    }
}
