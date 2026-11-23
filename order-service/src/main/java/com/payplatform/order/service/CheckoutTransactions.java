package com.payplatform.order.service;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.events.EventTypes;
import com.payplatform.core.events.PlatformTopics;
import com.payplatform.core.outbox.OutboxWriter;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.order.domain.CouponView;
import com.payplatform.order.domain.Order;
import com.payplatform.order.domain.OrderItem;
import com.payplatform.order.persistence.CouponRepository;
import com.payplatform.order.persistence.OrderRepository;
import com.payplatform.order.persistence.ProductRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The two transactional halves of checkout. Payment happens between them, outside any
 * database transaction.
 */
@Component
public class CheckoutTransactions {

    private final OrderRepository orders;
    private final ProductRepository products;
    private final CouponRepository couponRepository;
    private final CouponService coupons;
    private final OrderService orderService;
    private final OutboxWriter outbox;
    private final AuditService audit;
    private final Clock clock;

    public CheckoutTransactions(OrderRepository orders, ProductRepository products, CouponRepository couponRepository,
                                CouponService coupons, OrderService orderService, OutboxWriter outbox,
                                AuditService audit, Clock clock) {
        this.orders = orders;
        this.products = products;
        this.couponRepository = couponRepository;
        this.coupons = coupons;
        this.orderService = orderService;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Locks the order, re-prices it against the current catalog, and reserves stock and the
     * coupon. Any failure rolls back every reservation made so far.
     */
    @Transactional
    public OrderView begin(UUID orderId, UUID merchantScope, Long expectedTotalMinor) {
        Order order = orders.findByIdForUpdate(orderId).orElseThrow(() -> PlatformException.notFound("Order", orderId));
        CurrentActor.checkOwnership(merchantScope, order.getMerchantId(), "Order", orderId);
        if (!order.getStatus().isEditable()) {
            throw PlatformException.conflict("ORDER_NOT_CHECKOUTABLE",
                    "Order " + orderId + " cannot be checked out in status " + order.getStatus());
        }
        orderService.refreshPrices(order);
        orderService.reprice(order);
        if (expectedTotalMinor != null && expectedTotalMinor != order.getTotalMinor()) {
            throw PlatformException.conflict("PRICE_CHANGED",
                    "Order total is now " + order.getTotalMinor() + " (expected " + expectedTotalMinor + ")");
        }

        Instant now = clock.instant();
        // Reserve in a deterministic order so two checkouts sharing products cannot deadlock.
        List<OrderItem> sorted = order.getItems().stream()
                .sorted(Comparator.comparing(OrderItem::getProductId)).toList();
        for (OrderItem item : sorted) {
            int available = products.findById(item.getProductId()).orElseThrow().getStockQuantity();
            if (available < item.getQuantity()) {
                throw PlatformException.conflict("OUT_OF_STOCK", "Insufficient stock for SKU " + item.getSku());
            }
            products.adjustStock(item.getProductId(), -item.getQuantity(), now);
        }

        UUID reservedCouponId = null;
        if (order.getDiscountMinor() > 0) {
            CouponView coupon = coupons.find(order.getMerchantId(), order.getCouponCode())
                    .orElseThrow(() -> PlatformException.businessRule("COUPON_NOT_FOUND", "Coupon no longer exists"));
            if (couponRepository.redeem(coupon.id(), now) == 0) {
                throw PlatformException.businessRule("COUPON_EXHAUSTED",
                        "Coupon " + coupon.code() + " is no longer redeemable");
            }
            reservedCouponId = coupon.id();
        }

        order.beginCheckout(reservedCouponId, now);
        audit.record("CHECKOUT_STARTED", "ORDER", orderId, order.getMerchantId(),
                Map.of("totalMinor", order.getTotalMinor(), "attempt", order.getCheckoutAttempts()));
        return OrderView.from(orders.saveAndFlush(order));
    }

    /**
     * Records the payment outcome. On failure, releases the stock and coupon reserved by
     * {@link #begin}.
     */
    @Transactional
    public OrderView complete(UUID orderId, UUID paymentId, boolean paid, String failureReason) {
        Order order = orders.findByIdForUpdate(orderId).orElseThrow(() -> PlatformException.notFound("Order", orderId));
        Instant now = clock.instant();
        if (paid) {
            order.markPaid(paymentId, now);
            publish(EventTypes.ORDER_PAID, order);
        } else {
            for (OrderItem item : order.getItems().stream()
                    .sorted(Comparator.comparing(OrderItem::getProductId)).toList()) {
                products.releaseStock(item.getProductId(), item.getQuantity(), now);
            }
            if (order.getReservedCouponId() != null) {
                couponRepository.release(order.getReservedCouponId(), now);
            }
            order.markPaymentFailed(paymentId, failureReason, now);
            publish(EventTypes.ORDER_PAYMENT_FAILED, order);
        }
        audit.record(paid ? "CHECKOUT_COMPLETED" : "CHECKOUT_FAILED", "ORDER", orderId, order.getMerchantId(),
                paymentId == null ? Map.of() : Map.of("paymentId", paymentId));
        return OrderView.from(orders.saveAndFlush(order));
    }

    private void publish(String eventType, Order order) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", order.getId());
        data.put("customerId", order.getCustomerId());
        data.put("status", order.getStatus());
        data.put("totalMinor", order.getTotalMinor());
        data.put("currency", order.getCurrency());
        data.put("paymentId", order.getPaymentId());
        data.put("failureReason", order.getFailureReason());
        outbox.append(PlatformTopics.ORDERS, "ORDER", order.getId().toString(), eventType, order.getMerchantId(), data);
    }
}
