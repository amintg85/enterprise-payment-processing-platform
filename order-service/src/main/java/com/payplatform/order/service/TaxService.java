package com.payplatform.order.service;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.error.PlatformException;
import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.domain.TaxRate;
import com.payplatform.order.persistence.TaxRateRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class TaxService {

    public static final String CACHE = "tax-rates";

    public record TaxRateTable(String region, Map<TaxCategory, Integer> ratesBps) {
    }

    private final TaxRateRepository rates;
    private final AuditService audit;

    public TaxService(TaxRateRepository rates, AuditService audit) {
        this.rates = rates;
        this.audit = audit;
    }

    @Cacheable(cacheNames = CACHE, key = "#region")
    @Transactional(readOnly = true)
    public TaxRateTable ratesFor(String region) {
        List<TaxRate> regionRates = rates.findByRegion(region);
        if (regionRates.isEmpty()) {
            throw PlatformException.businessRule("UNKNOWN_TAX_REGION", "No tax rates configured for region " + region);
        }
        Map<TaxCategory, Integer> map = new EnumMap<>(TaxCategory.class);
        regionRates.forEach(r -> map.put(r.getTaxCategory(), r.getRateBps()));
        return new TaxRateTable(region, map);
    }

    @Transactional
    @CacheEvict(cacheNames = CACHE, key = "#region")
    public TaxRate upsert(String region, TaxCategory category, int rateBps) {
        TaxRate rate = rates.findByRegionAndTaxCategory(region, category)
                .map(existing -> {
                    existing.setRateBps(rateBps);
                    return existing;
                })
                .orElseGet(() -> rates.save(new TaxRate(region, category, rateBps)));
        audit.record("TAX_RATE_SET", "TAX_RATE", region + ":" + category, null, Map.of("rateBps", rateBps));
        return rate;
    }

    @Transactional(readOnly = true)
    public List<TaxRate> all() {
        return rates.findAllByOrderByRegionAscTaxCategoryAsc();
    }
}
