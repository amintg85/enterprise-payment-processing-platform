package com.payplatform.order.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import com.payplatform.order.pricing.PricingCalculator.LinePricing;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "order_items")
public class OrderItem extends AssignedIdEntity {

    private static final int MAX_QUANTITY = 1_000;

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private Order order;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(nullable = false)
    private String sku;

    @Column(nullable = false)
    private String name;

    @Column(name = "unit_price_minor", nullable = false)
    private long unitPriceMinor;

    @Column(nullable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "tax_category", nullable = false)
    private TaxCategory taxCategory;

    @Column(name = "discount_minor", nullable = false)
    private long discountMinor;

    @Column(name = "tax_minor", nullable = false)
    private long taxMinor;

    @Column(name = "line_total_minor", nullable = false)
    private long lineTotalMinor;

    protected OrderItem() {
    }

    OrderItem(Order order, ProductView product, int quantity) {
        validateQuantity(quantity);
        this.id = UUID.randomUUID();
        this.order = order;
        this.productId = product.id();
        this.sku = product.sku();
        this.name = product.name();
        this.unitPriceMinor = product.unitPriceMinor();
        this.taxCategory = product.taxCategory();
        this.quantity = quantity;
    }

    void increaseQuantity(int delta) {
        validateQuantity(quantity + delta);
        this.quantity += delta;
    }

    /** Refreshes the price snapshot from the current catalog view. */
    public void refreshFrom(ProductView product) {
        this.name = product.name();
        this.unitPriceMinor = product.unitPriceMinor();
        this.taxCategory = product.taxCategory();
    }

    void applyPricing(LinePricing pricing) {
        this.discountMinor = pricing.discountMinor();
        this.taxMinor = pricing.taxMinor();
        this.lineTotalMinor = pricing.totalMinor();
    }

    private static void validateQuantity(int quantity) {
        if (quantity <= 0 || quantity > MAX_QUANTITY) {
            throw new IllegalArgumentException("quantity must be between 1 and " + MAX_QUANTITY);
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public long getUnitPriceMinor() {
        return unitPriceMinor;
    }

    public int getQuantity() {
        return quantity;
    }

    public TaxCategory getTaxCategory() {
        return taxCategory;
    }

    public long getDiscountMinor() {
        return discountMinor;
    }

    public long getTaxMinor() {
        return taxMinor;
    }

    public long getLineTotalMinor() {
        return lineTotalMinor;
    }
}
