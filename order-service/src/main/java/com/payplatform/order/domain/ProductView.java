package com.payplatform.order.domain;

import java.util.UUID;

/**
 * Cacheable product details. Stock is intentionally excluded: it changes on every checkout and
 * is always read from (and reserved in) the database.
 */
public record ProductView(UUID id, UUID merchantId, String sku, String name, long unitPriceMinor, String currency,
                          TaxCategory taxCategory, boolean active) {
}
