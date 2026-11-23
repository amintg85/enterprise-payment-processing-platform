package com.payplatform.order.service;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.money.Money;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.order.domain.Product;
import com.payplatform.order.domain.ProductView;
import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.persistence.ProductRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Product catalog. Product details are cached in Redis under {@value #CACHE}; the cache manager
 * is transaction-aware, so evictions happen only after the updating transaction commits and a
 * concurrent reader cannot re-populate the cache with the pre-update row.
 */
@Service
public class CatalogService {

    public static final String CACHE = "products";

    private final ProductRepository products;
    private final AuditService audit;
    private final Clock clock;

    public CatalogService(ProductRepository products, AuditService audit, Clock clock) {
        this.products = products;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public Product create(UUID merchantId, String sku, String name, long unitPriceMinor, String currency,
                          TaxCategory taxCategory, int stock) {
        if (products.existsByMerchantIdAndSku(merchantId, sku)) {
            throw PlatformException.conflict("SKU_EXISTS", "SKU " + sku + " already exists for this merchant");
        }
        Product product = products.save(new Product(merchantId, sku, name, unitPriceMinor,
                Money.normalizeCurrency(currency), taxCategory, stock, clock.instant()));
        audit.record("PRODUCT_CREATED", "PRODUCT", product.getId(), merchantId,
                Map.of("sku", sku, "unitPriceMinor", unitPriceMinor, "stock", stock));
        return product;
    }

    @Transactional
    @CacheEvict(cacheNames = CACHE, key = "#productId")
    public Product update(UUID productId, UUID merchantScope, String name, Long unitPriceMinor, TaxCategory taxCategory,
                          Boolean active) {
        Product product = get(productId, merchantScope);
        Map<String, Object> changes = new HashMap<>();
        if (unitPriceMinor != null) {
            changes.put("unitPriceMinor", Map.of("from", product.getUnitPriceMinor(), "to", unitPriceMinor));
        }
        if (active != null) {
            changes.put("active", active);
        }
        product.update(name, unitPriceMinor, taxCategory, active, clock.instant());
        audit.record("PRODUCT_UPDATED", "PRODUCT", productId, product.getMerchantId(), changes);
        return product;
    }

    @Transactional
    public Product adjustStock(UUID productId, UUID merchantScope, int delta) {
        Product product = get(productId, merchantScope);
        if (products.adjustStock(productId, delta, clock.instant()) == 0) {
            throw PlatformException.businessRule("INVALID_STOCK_ADJUSTMENT",
                    "Stock of product " + productId + " cannot go below zero");
        }
        audit.record("STOCK_ADJUSTED", "PRODUCT", productId, product.getMerchantId(), Map.of("delta", delta));
        return products.findById(productId).orElseThrow();
    }

    /**
     * Cached product details used for pricing. Never contains stock.
     */
    @Cacheable(cacheNames = CACHE, key = "#productId")
    @Transactional(readOnly = true)
    public ProductView view(UUID productId) {
        return products.findById(productId).map(Product::view)
                .orElseThrow(() -> PlatformException.notFound("Product", productId));
    }

    @Transactional(readOnly = true)
    public Product get(UUID productId, UUID merchantScope) {
        Product product = products.findById(productId).orElseThrow(() -> PlatformException.notFound("Product", productId));
        CurrentActor.checkOwnership(merchantScope, product.getMerchantId(), "Product", productId);
        return product;
    }

    @Transactional(readOnly = true)
    public Page<Product> list(UUID merchantId, Pageable pageable) {
        return products.findByMerchantId(merchantId, pageable);
    }
}
