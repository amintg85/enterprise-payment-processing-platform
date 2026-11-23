-- Shared kernel: merchants, API users, idempotency keys, transactional outbox, audit log.

CREATE TABLE merchants (
    id          UUID PRIMARY KEY,
    name        VARCHAR(200) NOT NULL,
    status      VARCHAR(20)  NOT NULL,
    fee_bps     INTEGER      NOT NULL CHECK (fee_bps BETWEEN 0 AND 10000),
    version     BIGINT       NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE platform_users (
    id             UUID PRIMARY KEY,
    username       VARCHAR(100) NOT NULL UNIQUE,
    password_hash  VARCHAR(100) NOT NULL,
    role           VARCHAR(20)  NOT NULL,
    merchant_id    UUID REFERENCES merchants (id),
    enabled        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_user_role_scope CHECK (
        (role = 'MERCHANT' AND merchant_id IS NOT NULL) OR (role = 'ADMIN' AND merchant_id IS NULL))
);

CREATE TABLE idempotency_records (
    scope            VARCHAR(150) NOT NULL,
    idempotency_key  VARCHAR(255) NOT NULL,
    request_hash     VARCHAR(64)  NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    response_status  INTEGER,
    response_body    TEXT,
    locked_until     TIMESTAMPTZ  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    completed_at     TIMESTAMPTZ,
    PRIMARY KEY (scope, idempotency_key)
);

CREATE TABLE outbox_events (
    id                UUID PRIMARY KEY,
    aggregate_type    VARCHAR(50)   NOT NULL,
    aggregate_id      VARCHAR(100)  NOT NULL,
    event_type        VARCHAR(100)  NOT NULL,
    topic             VARCHAR(200)  NOT NULL,
    payload           TEXT          NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL,
    published_at      TIMESTAMPTZ,
    publish_attempts  INTEGER       NOT NULL DEFAULT 0,
    last_error        VARCHAR(1000)
);
CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at, id) WHERE published_at IS NULL;

CREATE TABLE audit_logs (
    id           UUID PRIMARY KEY,
    actor        VARCHAR(100) NOT NULL,
    action       VARCHAR(100) NOT NULL,
    entity_type  VARCHAR(50)  NOT NULL,
    entity_id    VARCHAR(200) NOT NULL,
    merchant_id  UUID,
    details      TEXT,
    created_at   TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_audit_created ON audit_logs (created_at DESC);
CREATE INDEX idx_audit_entity ON audit_logs (entity_type, entity_id);
CREATE INDEX idx_audit_merchant ON audit_logs (merchant_id, created_at DESC);
