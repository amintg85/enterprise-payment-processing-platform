CREATE TABLE refunds (
    id                   UUID PRIMARY KEY,
    payment_id           UUID         NOT NULL REFERENCES payments (id),
    merchant_id          UUID         NOT NULL REFERENCES merchants (id),
    amount_minor         BIGINT       NOT NULL CHECK (amount_minor > 0),
    currency             VARCHAR(3)   NOT NULL,
    status               VARCHAR(20)  NOT NULL,
    reason               VARCHAR(200),
    idempotency_key      VARCHAR(255),
    processor_reference  VARCHAR(100),
    failure_message      VARCHAR(500),
    created_at           TIMESTAMPTZ  NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_refund_idempotency UNIQUE (merchant_id, idempotency_key)
);
CREATE INDEX idx_refunds_payment ON refunds (payment_id, created_at);
