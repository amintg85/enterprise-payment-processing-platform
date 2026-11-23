CREATE TABLE webhook_endpoints (
    id           UUID PRIMARY KEY,
    merchant_id  UUID          NOT NULL REFERENCES merchants (id),
    url          VARCHAR(2000) NOT NULL,
    secret       VARCHAR(100)  NOT NULL,
    event_types  VARCHAR(1000) NOT NULL,
    active       BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ   NOT NULL,
    updated_at   TIMESTAMPTZ   NOT NULL
);
CREATE INDEX idx_webhook_endpoints_merchant ON webhook_endpoints (merchant_id) WHERE active;

CREATE TABLE webhook_deliveries (
    id                UUID PRIMARY KEY,
    endpoint_id       UUID          NOT NULL REFERENCES webhook_endpoints (id),
    merchant_id       UUID          NOT NULL,
    event_id          UUID          NOT NULL,
    event_type        VARCHAR(100)  NOT NULL,
    payload           TEXT          NOT NULL,
    status            VARCHAR(20)   NOT NULL,
    attempt_count     INTEGER       NOT NULL DEFAULT 0,
    next_attempt_at   TIMESTAMPTZ   NOT NULL,
    last_status_code  INTEGER,
    last_error        VARCHAR(1000),
    delivered_at      TIMESTAMPTZ,
    version           BIGINT        NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ   NOT NULL,
    updated_at        TIMESTAMPTZ   NOT NULL,
    -- An event is delivered to a given endpoint at most once (consumer-side de-duplication backstop).
    CONSTRAINT uq_delivery_endpoint_event UNIQUE (endpoint_id, event_id)
);
CREATE INDEX idx_webhook_deliveries_due ON webhook_deliveries (next_attempt_at) WHERE status IN ('PENDING', 'RETRYING');
CREATE INDEX idx_webhook_deliveries_merchant ON webhook_deliveries (merchant_id, created_at DESC);

CREATE TABLE processed_events (
    consumer_name  VARCHAR(100) NOT NULL,
    event_id       UUID         NOT NULL,
    processed_at   TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (consumer_name, event_id)
);

CREATE TABLE notifications (
    id           UUID PRIMARY KEY,
    event_id     UUID         NOT NULL,
    merchant_id  UUID         NOT NULL,
    customer_id  VARCHAR(100),
    channel      VARCHAR(20)  NOT NULL,
    template     VARCHAR(100) NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_notifications_event ON notifications (event_id);

CREATE TABLE dead_letter_events (
    id             UUID PRIMARY KEY,
    source_topic   VARCHAR(200)  NOT NULL,
    partition_no   INTEGER,
    offset_no      BIGINT,
    message_key    VARCHAR(200),
    payload        TEXT,
    error_message  VARCHAR(2000),
    created_at     TIMESTAMPTZ   NOT NULL
);
