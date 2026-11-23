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
@Table(name = "products")
public class Product extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(nullable = false)
    private String sku;

    @Column(nullable = false)
    private String name;

    @Column(name = "unit_price_minor", nullable = false)
    private long unitPriceMinor;

    @Column(nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "tax_category", nullable = false)
    private TaxCategory taxCategory;

    @Column(name = "stock_quantity", nullable = false)
    private int stockQuantity;

    @Column(nullable = false)
    private boolean active;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Product() {
    }

    public Product(UUID merchantId, String sku, String name, long unitPriceMinor, String currency,
                   TaxCategory taxCategory, int stockQuantity, Instant now) {
        if (unitPriceMinor < 0 || stockQuantity < 0) {
            throw new IllegalArgumentException("price and stock must be >= 0");
        }
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.sku = sku;
        this.name = name;
        this.unitPriceMinor = unitPriceMinor;
        this.currency = currency;
        this.taxCategory = taxCategory;
        this.stockQuantity = stockQuantity;
        this.active = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String name, Long unitPriceMinor, TaxCategory taxCategory, Boolean active, Instant now) {
        if (name != null) {
            this.name = name;
        }
        if (unitPriceMinor != null) {
            if (unitPriceMinor < 0) {
                throw new IllegalArgumentException("price must be >= 0");
            }
            this.unitPriceMinor = unitPriceMinor;
        }
        if (taxCategory != null) {
            this.taxCategory = taxCategory;
        }
        if (active != null) {
            this.active = active;
        }
        this.updatedAt = now;
    }

    public ProductView view() {
        return new ProductView(id, merchantId, sku, name, unitPriceMinor, currency, taxCategory, active);
    }

    public UUID getId() {
        return id;
    }

    public UUID getMerchantId() {
        return merchantId;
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

    public String getCurrency() {
        return currency;
    }

    public TaxCategory getTaxCategory() {
        return taxCategory;
    }

    public int getStockQuantity() {
        return stockQuantity;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
