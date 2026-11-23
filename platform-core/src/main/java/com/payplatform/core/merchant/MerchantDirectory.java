package com.payplatform.core.merchant;

import com.payplatform.core.error.PlatformException;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Read-through cached lookup of merchant settings. Writes go through {@link MerchantService},
 * which evicts the corresponding cache entry after commit.
 */
@Component
public class MerchantDirectory {

    public static final String CACHE = "merchants";

    private final MerchantRepository repository;

    public MerchantDirectory(MerchantRepository repository) {
        this.repository = repository;
    }

    @Cacheable(cacheNames = CACHE, key = "#merchantId")
    @Transactional(readOnly = true)
    public MerchantSnapshot get(UUID merchantId) {
        return repository.findById(merchantId)
                .map(Merchant::snapshot)
                .orElseThrow(() -> PlatformException.notFound("Merchant", merchantId));
    }
}
