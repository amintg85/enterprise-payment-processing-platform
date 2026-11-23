package com.payplatform.order.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "tax_rates")
public class TaxRate extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String region;

    @Enumerated(EnumType.STRING)
    @Column(name = "tax_category", nullable = false)
    private TaxCategory taxCategory;

    @Column(name = "rate_bps", nullable = false)
    private int rateBps;

    protected TaxRate() {
    }

    public TaxRate(String region, TaxCategory taxCategory, int rateBps) {
        this.id = UUID.randomUUID();
        this.region = region;
        this.taxCategory = taxCategory;
        setRateBps(rateBps);
    }

    public void setRateBps(int rateBps) {
        if (rateBps < 0 || rateBps > 10_000) {
            throw new IllegalArgumentException("rateBps must be between 0 and 10000");
        }
        this.rateBps = rateBps;
    }

    public UUID getId() {
        return id;
    }

    public String getRegion() {
        return region;
    }

    public TaxCategory getTaxCategory() {
        return taxCategory;
    }

    public int getRateBps() {
        return rateBps;
    }
}
