package com.payplatform.core.merchant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.payplatform.core.error.PlatformException;

import java.util.UUID;

/**
 * Immutable, cacheable view of the merchant settings that hot paths (payment capture) need.
 */
public record MerchantSnapshot(UUID id, String name, MerchantStatus status, int feeBps) {

    @JsonIgnore
    public boolean isActive() {
        return status == MerchantStatus.ACTIVE;
    }

    public MerchantSnapshot requireActive() {
        if (!isActive()) {
            throw PlatformException.businessRule("MERCHANT_INACTIVE", "Merchant " + id + " is not active");
        }
        return this;
    }
}
