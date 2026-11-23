package com.payplatform.order.domain;

import com.payplatform.core.error.PlatformException;
import com.payplatform.core.persistence.AssignedIdEntity;
import com.payplatform.order.pricing.PricingCalculator.LinePricing;
import com.payplatform.order.pricing.PricingCalculator.PricingResult;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Entity
@Table(name = "orders")
public class Order extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(nullable = false)
    private String currency;

    @Column(name = "tax_region", nullable = false)
    private String taxRegion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    @Column(name = "coupon_code")
    private String couponCode;

    @Column(name = "subtotal_minor", nullable = false)
    private long subtotalMinor;

    @Column(name = "discount_minor", nullable = false)
    private long discountMinor;

    @Column(name = "tax_minor", nullable = false)
    private long taxMinor;

    @Column(name = "total_minor", nullable = false)
    private long totalMinor;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "checkout_attempts", nullable = false)
    private int checkoutAttempts;

    @Column(name = "reserved_coupon_id")
    private UUID reservedCouponId;

    @Column(name = "failure_reason")
    private String failureReason;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sku ASC")
    private List<OrderItem> items = new ArrayList<>();

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Order() {
    }

    public Order(UUID merchantId, String customerId, String currency, String taxRegion, Instant now) {
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.customerId = customerId;
        this.currency = currency;
        this.taxRegion = taxRegion;
        this.status = OrderStatus.DRAFT;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void addItem(ProductView product, int quantity, Instant now) {
        prepareForEdit();
        if (!product.currency().equals(currency)) {
            throw PlatformException.businessRule("CURRENCY_MISMATCH",
                    "Product currency " + product.currency() + " differs from order currency " + currency);
        }
        Optional<OrderItem> existing = items.stream().filter(i -> i.getProductId().equals(product.id())).findFirst();
        if (existing.isPresent()) {
            existing.get().increaseQuantity(quantity);
        } else {
            items.add(new OrderItem(this, product, quantity));
        }
        touch(now);
    }

    public void removeItem(UUID itemId, Instant now) {
        prepareForEdit();
        boolean removed = items.removeIf(i -> i.getId().equals(itemId));
        if (!removed) {
            throw PlatformException.notFound("Order item", itemId);
        }
        touch(now);
    }

    public void applyCoupon(String code, Instant now) {
        prepareForEdit();
        this.couponCode = code;
        touch(now);
    }

    public void removeCoupon(Instant now) {
        prepareForEdit();
        this.couponCode = null;
        touch(now);
    }

    /** Re-prices each line with the given current unit prices and stores the pricing result. */
    public void applyPricing(PricingResult result) {
        Map<String, LinePricing> byItem = result.lines().stream()
                .collect(Collectors.toMap(LinePricing::key, Function.identity()));
        for (OrderItem item : items) {
            item.applyPricing(byItem.get(item.getId().toString()));
        }
        this.subtotalMinor = result.subtotalMinor();
        this.discountMinor = result.discountMinor();
        this.taxMinor = result.taxMinor();
        this.totalMinor = result.totalMinor();
    }

    public void beginCheckout(UUID reservedCouponId, Instant now) {
        if (!status.isEditable()) {
            throw PlatformException.conflict("ORDER_NOT_CHECKOUTABLE",
                    "Order " + id + " cannot be checked out in status " + status);
        }
        if (items.isEmpty()) {
            throw PlatformException.businessRule("ORDER_EMPTY", "Order " + id + " has no items");
        }
        this.status = OrderStatus.CHECKOUT_IN_PROGRESS;
        this.checkoutAttempts++;
        this.reservedCouponId = reservedCouponId;
        this.failureReason = null;
        touch(now);
    }

    public void markPaid(UUID paymentId, Instant now) {
        requireStatus(OrderStatus.CHECKOUT_IN_PROGRESS);
        this.status = OrderStatus.PAID;
        this.paymentId = paymentId;
        touch(now);
    }

    public void markPaymentFailed(UUID paymentId, String reason, Instant now) {
        requireStatus(OrderStatus.CHECKOUT_IN_PROGRESS);
        this.status = OrderStatus.PAYMENT_FAILED;
        this.paymentId = paymentId;
        this.reservedCouponId = null;
        this.failureReason = reason;
        touch(now);
    }

    private void prepareForEdit() {
        if (!status.isEditable()) {
            throw PlatformException.conflict("ORDER_NOT_EDITABLE", "Order " + id + " cannot be modified in status " + status);
        }
        if (status == OrderStatus.PAYMENT_FAILED) {
            status = OrderStatus.DRAFT;
        }
    }

    private void requireStatus(OrderStatus expected) {
        if (status != expected) {
            throw PlatformException.conflict("INVALID_ORDER_STATE",
                    "Order " + id + " is " + status + ", expected " + expected);
        }
    }

    private void touch(Instant now) {
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getCurrency() {
        return currency;
    }

    public String getTaxRegion() {
        return taxRegion;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public String getCouponCode() {
        return couponCode;
    }

    public long getSubtotalMinor() {
        return subtotalMinor;
    }

    public long getDiscountMinor() {
        return discountMinor;
    }

    public long getTaxMinor() {
        return taxMinor;
    }

    public long getTotalMinor() {
        return totalMinor;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public int getCheckoutAttempts() {
        return checkoutAttempts;
    }

    public UUID getReservedCouponId() {
        return reservedCouponId;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
