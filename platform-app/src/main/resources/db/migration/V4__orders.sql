CREATE TABLE products (
    id                UUID PRIMARY KEY,
    merchant_id       UUID         NOT NULL REFERENCES merchants (id),
    sku               VARCHAR(64)  NOT NULL,
    name              VARCHAR(200) NOT NULL,
    unit_price_minor  BIGINT       NOT NULL CHECK (unit_price_minor >= 0),
    currency          VARCHAR(3)   NOT NULL,
    tax_category      VARCHAR(20)  NOT NULL,
    stock_quantity    INTEGER      NOT NULL CHECK (stock_quantity >= 0),
    active            BOOLEAN      NOT NULL DEFAULT TRUE,
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_product_sku UNIQUE (merchant_id, sku)
);

CREATE TABLE coupons (
    id                UUID PRIMARY KEY,
    merchant_id       UUID        NOT NULL REFERENCES merchants (id),
    code              VARCHAR(50) NOT NULL,
    discount_type     VARCHAR(20) NOT NULL,
    discount_value    BIGINT      NOT NULL CHECK (discount_value > 0),
    currency          VARCHAR(3),
    min_order_minor   BIGINT      NOT NULL DEFAULT 0,
    max_redemptions   INTEGER,
    redemption_count  INTEGER     NOT NULL DEFAULT 0,
    valid_from        TIMESTAMPTZ,
    valid_until       TIMESTAMPTZ,
    active            BOOLEAN     NOT NULL DEFAULT TRUE,
    version           BIGINT      NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ NOT NULL,
    updated_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_coupon_code UNIQUE (merchant_id, code),
    CONSTRAINT chk_coupon_redemptions CHECK (
        redemption_count >= 0 AND (max_redemptions IS NULL OR redemption_count <= max_redemptions))
);

CREATE TABLE tax_rates (
    id            UUID PRIMARY KEY,
    region        VARCHAR(20) NOT NULL,
    tax_category  VARCHAR(20) NOT NULL,
    rate_bps      INTEGER     NOT NULL CHECK (rate_bps BETWEEN 0 AND 10000),
    CONSTRAINT uq_tax_rate UNIQUE (region, tax_category)
);

CREATE TABLE orders (
    id                  UUID PRIMARY KEY,
    merchant_id         UUID         NOT NULL REFERENCES merchants (id),
    customer_id         VARCHAR(100) NOT NULL,
    currency            VARCHAR(3)   NOT NULL,
    tax_region          VARCHAR(20)  NOT NULL,
    status              VARCHAR(30)  NOT NULL,
    coupon_code         VARCHAR(50),
    subtotal_minor      BIGINT       NOT NULL DEFAULT 0,
    discount_minor      BIGINT       NOT NULL DEFAULT 0,
    tax_minor           BIGINT       NOT NULL DEFAULT 0,
    total_minor         BIGINT       NOT NULL DEFAULT 0,
    payment_id          UUID,
    checkout_attempts   INTEGER      NOT NULL DEFAULT 0,
    reserved_coupon_id  UUID,
    failure_reason      VARCHAR(200),
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_orders_merchant_created ON orders (merchant_id, created_at DESC);
CREATE INDEX idx_orders_status_updated ON orders (status, updated_at);

CREATE TABLE order_items (
    id                UUID PRIMARY KEY,
    order_id          UUID         NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id        UUID         NOT NULL REFERENCES products (id),
    sku               VARCHAR(64)  NOT NULL,
    name              VARCHAR(200) NOT NULL,
    unit_price_minor  BIGINT       NOT NULL,
    quantity          INTEGER      NOT NULL CHECK (quantity > 0),
    tax_category      VARCHAR(20)  NOT NULL,
    discount_minor    BIGINT       NOT NULL DEFAULT 0,
    tax_minor         BIGINT       NOT NULL DEFAULT 0,
    line_total_minor  BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_order_item_product UNIQUE (order_id, product_id)
);
