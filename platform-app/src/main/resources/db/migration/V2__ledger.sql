-- Double-entry ledger. Balance convention for every account: balance = credits - debits.

CREATE TABLE ledger_accounts (
    id             UUID PRIMARY KEY,
    account_type   VARCHAR(30)  NOT NULL,
    owner_id       VARCHAR(100) NOT NULL,
    currency       VARCHAR(3)   NOT NULL,
    balance_minor  BIGINT       NOT NULL DEFAULT 0,
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL,
    updated_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_account_owner UNIQUE (account_type, owner_id, currency),
    -- Defence in depth for the application-level overdraft check.
    CONSTRAINT chk_wallet_non_negative CHECK (account_type <> 'CUSTOMER_WALLET' OR balance_minor >= 0)
);

CREATE TABLE journal_entries (
    id              UUID PRIMARY KEY,
    reference_type  VARCHAR(40)  NOT NULL,
    reference_id    VARCHAR(300) NOT NULL,
    currency        VARCHAR(3)   NOT NULL,
    description     VARCHAR(500),
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_journal_reference UNIQUE (reference_type, reference_id)
);

CREATE TABLE ledger_entries (
    id                   UUID PRIMARY KEY,
    journal_id           UUID        NOT NULL REFERENCES journal_entries (id),
    account_id           UUID        NOT NULL REFERENCES ledger_accounts (id),
    direction            VARCHAR(6)  NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount_minor         BIGINT      NOT NULL CHECK (amount_minor > 0),
    balance_after_minor  BIGINT      NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_ledger_entries_account ON ledger_entries (account_id, created_at DESC, id DESC);
CREATE INDEX idx_ledger_entries_journal ON ledger_entries (journal_id);
