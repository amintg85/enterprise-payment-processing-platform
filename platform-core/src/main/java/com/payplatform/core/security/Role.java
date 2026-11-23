package com.payplatform.core.security;

public enum Role {
    /** Platform operator: full read access across merchants and access to admin endpoints. */
    ADMIN,
    /** Merchant API client: restricted to the merchant's own resources. */
    MERCHANT
}
