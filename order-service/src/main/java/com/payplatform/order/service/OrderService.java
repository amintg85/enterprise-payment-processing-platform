package com.payplatform.order.service;

import com.payplatform.core.error.PlatformException;
import com.payplatform.core.money.Money;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.CouponView;
import com.payplatform.order.domain.Order;
import com.payplatform.order.domain.OrderItem;
import com.payplatform.order.domain.ProductView;
import com.payplatform.order.persistence.OrderRepository;
import com.payplatform.order.pricing.PricingCalculator;
import com.payplatform.order.pricing.PricingCalculator.CouponTerms;
import com.payplatform.order.pricing.PricingCalculator.LineInput;
import com.payplatform.payment.config.PaymentProperties;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Cart-style order editing. Concurrent edits of the same order are detected with optimistic
 * locking (version column) and surface as 409 CONCURRENT_MODIFICATION.
 */
@Service
public class OrderService {

    private final OrderRepository orders;
    private final CatalogService catalog;
    private final CouponService coupons;
    private final TaxService taxes;
    private final PaymentProperties paymentProperties;
    private final Clock clock;

    public OrderService(OrderRepository orders, CatalogService catalog, CouponService coupons, TaxService taxes,
                        PaymentProperties paymentProperties, Clock clock) {
        this.orders = orders;
        this.catalog = catalog;
        this.coupons = coupons;
        this.taxes = taxes;
        this.paymentProperties = paymentProperties;
        this.clock = clock;
    }

    @Transactional
    public OrderView create(UUID merchantId, String customerId, String currency, String taxRegion) {
        String normalizedCurrency = Money.normalizeCurrency(currency);
        if (!paymentProperties.getSupportedCurrencies().contains(normalizedCurrency)) {
            throw PlatformException.businessRule("UNSUPPORTED_CURRENCY", "Currency " + currency + " is not supported");
        }
        String region = taxRegion.trim().toUpperCase();
        taxes.ratesFor(region);
        return OrderView.from(orders.save(new Order(merchantId, customerId, normalizedCurrency, region, clock.instant())));
    }

    @Transactional(readOnly = true)
    public OrderView get(UUID orderId, UUID merchantScope) {
        return OrderView.from(load(orderId, merchantScope));
    }

    @Transactional(readOnly = true)
    public Page<OrderView> list(UUID merchantId, Pageable pageable) {
        return orders.findByMerchantIdOrderByCreatedAtDesc(merchantId, pageable).map(OrderView::from);
    }

    @Transactional
    public OrderView addItem(UUID orderId, UUID merchantScope, UUID productId, int quantity) {
        Order order = load(orderId, merchantScope);
        ProductView product = catalog.view(productId);
        if (!product.merchantId().equals(order.getMerchantId())) {
            throw PlatformException.notFound("Product", productId);
        }
        if (!product.active()) {
            throw PlatformException.businessRule("PRODUCT_INACTIVE", "Product " + productId + " is not available");
        }
        order.addItem(product, quantity, clock.instant());
        reprice(order);
        return OrderView.from(orders.saveAndFlush(order));
    }

    @Transactional
    public OrderView removeItem(UUID orderId, UUID merchantScope, UUID itemId) {
        Order order = load(orderId, merchantScope);
        order.removeItem(itemId, clock.instant());
        reprice(order);
        return OrderView.from(orders.saveAndFlush(order));
    }

    @Transactional
    public OrderView applyCoupon(UUID orderId, UUID merchantScope, String rawCode) {
        Order order = load(orderId, merchantScope);
        String code = CouponService.normalizeCode(rawCode);
        CouponView coupon = coupons.find(order.getMerchantId(), code)
                .orElseThrow(() -> PlatformException.businessRule("COUPON_NOT_FOUND", "Coupon " + code + " not found"));
        Instant now = clock.instant();
        if (!coupon.isValidAt(now)) {
            throw PlatformException.businessRule("COUPON_NOT_VALID", "Coupon " + code + " is not currently valid");
        }
        if (coupon.discountType() == CouponType.FIXED_AMOUNT && !coupon.currency().equals(order.getCurrency())) {
            throw PlatformException.businessRule("COUPON_CURRENCY_MISMATCH", "Coupon currency does not match the order");
        }
        if (!coupons.hasRedemptionsLeft(coupon.id())) {
            throw PlatformException.businessRule("COUPON_EXHAUSTED", "Coupon " + code + " has no redemptions left");
        }
        if (order.getSubtotalMinor() < coupon.minOrderMinor()) {
            throw PlatformException.businessRule("COUPON_MIN_ORDER_NOT_MET",
                    "Order subtotal must be at least " + coupon.minOrderMinor() + " to use coupon " + code);
        }
        order.applyCoupon(code, now);
        reprice(order);
        return OrderView.from(orders.saveAndFlush(order));
    }

    @Transactional
    public OrderView removeCoupon(UUID orderId, UUID merchantScope) {
        Order order = load(orderId, merchantScope);
        order.removeCoupon(clock.instant());
        reprice(order);
        return OrderView.from(orders.saveAndFlush(order));
    }

    /**
     * Recomputes all totals from the items' price snapshots, the attached coupon (if still valid)
     * and the region's tax rates.
     */
    public void reprice(Order order) {
        List<LineInput> lines = order.getItems().stream()
                .map(i -> new LineInput(i.getId().toString(), i.getUnitPriceMinor(), i.getQuantity(), i.getTaxCategory()))
                .toList();
        CouponTerms terms = null;
        if (order.getCouponCode() != null) {
            Instant now = clock.instant();
            terms = coupons.find(order.getMerchantId(), order.getCouponCode())
                    .filter(c -> c.isValidAt(now))
                    .filter(c -> c.discountType() != CouponType.FIXED_AMOUNT || c.currency().equals(order.getCurrency()))
                    .map(CouponView::terms)
                    .orElse(null);
        }
        try {
            order.applyPricing(PricingCalculator.price(lines, terms, taxes.ratesFor(order.getTaxRegion()).ratesBps()));
        } catch (PricingCalculator.MissingTaxRateException e) {
            throw PlatformException.businessRule("TAX_RATE_MISSING",
                    "Region " + order.getTaxRegion() + " has no rate for category " + e.category());
        }
    }

    /** Refreshes each item's price snapshot from the current catalog. */
    public void refreshPrices(Order order) {
        for (OrderItem item : order.getItems()) {
            ProductView product = catalog.view(item.getProductId());
            if (!product.active()) {
                throw PlatformException.businessRule("PRODUCT_INACTIVE", "Product " + product.id() + " is no longer available");
            }
            item.refreshFrom(product);
        }
    }

    private Order load(UUID orderId, UUID merchantScope) {
        Order order = orders.findById(orderId).orElseThrow(() -> PlatformException.notFound("Order", orderId));
        CurrentActor.checkOwnership(merchantScope, order.getMerchantId(), "Order", orderId);
        return order;
    }
}
