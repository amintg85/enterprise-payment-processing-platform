CREATE TABLE reconciliation_runs (
    id              UUID PRIMARY KEY,
    status          VARCHAR(20)  NOT NULL,
    mismatch_count  INTEGER      NOT NULL,
    details         TEXT         NOT NULL,
    triggered_by    VARCHAR(100) NOT NULL,
    started_at      TIMESTAMPTZ  NOT NULL,
    finished_at     TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_reconciliation_runs_started ON reconciliation_runs (started_at DESC);

-- SAMPLE tax rates for development and tests only. They are illustrative values, not
-- authoritative tax rates for any jurisdiction. Adjust through PUT /api/v1/admin/tax-rates.
INSERT INTO tax_rates (id, region, tax_category, rate_bps) VALUES
    (gen_random_uuid(), 'US-CA', 'STANDARD', 725),
    (gen_random_uuid(), 'US-CA', 'REDUCED', 725),
    (gen_random_uuid(), 'US-CA', 'EXEMPT', 0),
    (gen_random_uuid(), 'US-NY', 'STANDARD', 400),
    (gen_random_uuid(), 'US-NY', 'REDUCED', 400),
    (gen_random_uuid(), 'US-NY', 'EXEMPT', 0),
    (gen_random_uuid(), 'US-OR', 'STANDARD', 0),
    (gen_random_uuid(), 'US-OR', 'REDUCED', 0),
    (gen_random_uuid(), 'US-OR', 'EXEMPT', 0),
    (gen_random_uuid(), 'DE', 'STANDARD', 1900),
    (gen_random_uuid(), 'DE', 'REDUCED', 700),
    (gen_random_uuid(), 'DE', 'EXEMPT', 0),
    (gen_random_uuid(), 'GB', 'STANDARD', 2000),
    (gen_random_uuid(), 'GB', 'REDUCED', 500),
    (gen_random_uuid(), 'GB', 'EXEMPT', 0);
