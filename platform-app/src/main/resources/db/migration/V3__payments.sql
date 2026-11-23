CREATE TABLE payments (
    id                     UUID PRIMARY KEY,
    merchant_id            UUID         NOT NULL REFERENCES merchants (id),
    customer_id            VARCHAR(100) NOT NULL,
    order_id               UUID,
    amount_minor           BIGINT       NOT NULL CHECK (amount_minor > 0),
    currency               VARCHAR(3)   NOT NULL,
    method                 VARCHAR(20)  NOT NULL,
    capture_mode           VARCHAR(20)  NOT NULL,
    status                 VARCHAR(30)  NOT NULL,
    payment_token          VARCHAR(100),
    captured_amount_minor  BIGINT       NOT NULL DEFAULT 0,
    refunded_amount_minor  BIGINT       NOT NULL DEFAULT 0,
    fee_minor              BIGINT       NOT NULL DEFAULT 0,
    processor_reference    VARCHAR(100),
    failure_code           VARCHAR(50),
    failure_message        VARCHAR(500),
    idempotency_key        VARCHAR(255),
    version                BIGINT       NOT NULL DEFAULT 0,
    created_at             TIMESTAMPTZ  NOT NULL,
    updated_at             TIMESTAMPTZ  NOT NULL,
    -- Second line of defence against duplicate charges (NULL keys are not constrained).
    CONSTRAINT uq_payment_idempotency UNIQUE (merchant_id, idempotency_key),
    CONSTRAINT chk_payment_capture_bounds CHECK (captured_amount_minor BETWEEN 0 AND amount_minor),
    CONSTRAINT chk_payment_refund_bounds CHECK (refunded_amount_minor BETWEEN 0 AND captured_amount_minor)
);
CREATE INDEX idx_payments_merchant_created ON payments (merchant_id, created_at DESC);
CREATE INDEX idx_payments_status_updated ON payments (status, updated_at);
CREATE INDEX idx_payments_order ON payments (order_id) WHERE order_id IS NOT NULL;

CREATE TABLE payment_attempts (
    id              UUID PRIMARY KEY,
    payment_id      UUID        NOT NULL REFERENCES payments (id),
    operation       VARCHAR(20) NOT NULL,
    outcome         VARCHAR(20) NOT NULL,
    attempt_number  INTEGER     NOT NULL,
    error_code      VARCHAR(50),
    error_message   VARCHAR(500),
    created_at      TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_payment_attempts_payment ON payment_attempts (payment_id, created_at);
