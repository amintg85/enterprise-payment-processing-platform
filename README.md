# Enterprise Payment Processing Platform

A payment processing backend built as a **modular monolith** with Java 21, Spring Boot 3.5,
PostgreSQL, Redis and Apache Kafka. It covers the full money flow:

- **payments:** authorize, capture, void, retries, idempotency;
- **orders and checkout:** coupons, sales tax, stock reservation;
- **refunds:** full and partial, safe under concurrency;
- **a double-entry ledger:** customer wallets and merchant balances;
- **webhooks and notifications:** asynchronous delivery driven by Kafka;
- **admin:** search, reporting, reconciliation and audit.

The emphasis is on correctness under concurrency and on tests that exercise real infrastructure
through Testcontainers.

> The payment processor is simulated (`SimulatedPaymentProcessor`) and customer notifications
> are only logged. There is no real card network or email integration.

## Modules

| Module | Responsibility |
|---|---|
| `platform-core` | Shared kernel: `Money` and basis-point math, problem-detail errors, request idempotency, transactional outbox, audit log, merchants, security principal |
| `ledger-service` | Double-entry accounts and journals with deterministic row locking, wallets, ledger integrity checks |
| `payment-service` | Payment state machine, processor gateway with retry and backoff, capture/void, ledger posting, payment events |
| `order-service` | Catalog, coupons, tax rates, pure pricing engine, checkout saga with stock and coupon reservation |
| `refund-service` | Full and partial refunds serialized per payment, duplicate prevention, ledger reversal |
| `notification-service` | Kafka consumers with de-duplication and DLT handling, signed webhook delivery with persistent exponential backoff |
| `admin-service` | Merchant onboarding, cross-merchant payment search, merchant reports, reconciliation runs, audit search, ops summary |
| `platform-app` | Spring Boot application: security, Redis/Kafka/OpenAPI configuration, Flyway migrations, integration tests |

More detail: [docs/architecture.md](docs/architecture.md) · [docs/api.md](docs/api.md) ·
[docs/testing.md](docs/testing.md) · [engineering-tasks/](engineering-tasks/README.md)

## Tech stack

Java 21 · Spring Boot 3.5 (Web, Data JPA, Security, Validation, Cache, Actuator) · Spring Kafka ·
PostgreSQL 16 + Flyway · Redis 7 · Apache Kafka 3.9 (KRaft) · springdoc-openapi · Micrometer +
Prometheus · JUnit 5, Mockito, AssertJ, Awaitility, Testcontainers · Maven Wrapper · Docker
Compose · GitHub Actions.

## Quick start (Docker Compose)

Requirements: Docker with Compose v2, and about 2 GB of memory for the containers.

```bash
cp .env.example .env        # set PLATFORM_ADMIN_PASSWORD (at least 12 characters)
docker compose up --build
```

- API: http://localhost:8080
- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health

The admin user is created on first start from `PLATFORM_ADMIN_USERNAME` / `PLATFORM_ADMIN_PASSWORD`.

## Local development

Requirements: JDK 21 and Docker. Maven is not required, because the wrapper downloads it.

```bash
docker compose up -d postgres redis kafka        # infrastructure only
export PLATFORM_ADMIN_USERNAME=admin PLATFORM_ADMIN_PASSWORD=change-me-local-admin
./mvnw -pl platform-app -am spring-boot:run      # Windows: mvnw.cmd
```

Configuration is in `platform-app/src/main/resources/application.yml`. Every connection setting
is an environment variable with a local default that matches `docker-compose.yml`:

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | `localhost:5432/payments`, `payments`, `payments` | PostgreSQL |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Redis cache |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka |
| `PLATFORM_ADMIN_USERNAME`, `PLATFORM_ADMIN_PASSWORD` | unset | Bootstrap admin (skipped if unset) |
| `WEBHOOKS_ALLOW_HTTP`, `WEBHOOKS_ALLOW_PRIVATE_NETWORKS` | `false` | Relax SSRF checks for local webhook receivers |
| `API_DOCS_ENABLED` | `true` | Swagger UI and OpenAPI JSON |

## Walkthrough

```bash
ADMIN="admin:$PLATFORM_ADMIN_PASSWORD"; API=http://localhost:8080/api/v1

# 1. Onboard a merchant (2.9% fee) with its API user
curl -s -u "$ADMIN" -H 'Content-Type: application/json' -X POST $API/admin/merchants \
  -d '{"name":"Demo Shop","feeBps":290,"username":"demo-shop","password":"demo-shop-password"}'
M="demo-shop:demo-shop-password"

# 2. Product and order (US-CA sample tax 7.25%)
PRODUCT=$(curl -s -u "$M" -H 'Content-Type: application/json' -X POST $API/products \
  -d '{"sku":"MUG-1","name":"Mug","unitPriceMinor":1250,"currency":"USD","taxCategory":"STANDARD","stockQuantity":5}' | jq -r .id)
ORDER=$(curl -s -u "$M" -H 'Content-Type: application/json' -X POST $API/orders \
  -d '{"customerId":"cus_1","currency":"USD","taxRegion":"US-CA"}' | jq -r .id)
curl -s -u "$M" -H 'Content-Type: application/json' -X POST $API/orders/$ORDER/items \
  -d "{\"productId\":\"$PRODUCT\",\"quantity\":2}" | jq '{subtotalMinor,taxMinor,totalMinor}'

# 3. Checkout (idempotent), then a partial refund
PAYMENT=$(curl -s -u "$M" -H 'Content-Type: application/json' -H 'Idempotency-Key: checkout-1' \
  -X POST $API/orders/$ORDER/checkout -d '{"paymentMethod":"CARD","paymentToken":"tok_visa"}' | jq -r .paymentId)
curl -s -u "$M" -H 'Content-Type: application/json' -H 'Idempotency-Key: refund-1' \
  -X POST $API/payments/$PAYMENT/refunds -d '{"amountMinor":500}'

# 4. Balances, reconciliation
curl -s -u "$M" $API/ledger/balances
curl -s -u "$ADMIN" -X POST $API/admin/reconciliation/runs | jq '{status,mismatchCount}'
```

Simulated processor tokens: `tok_visa`, `tok_decline`, `tok_insufficient`, `tok_unavailable`,
`tok_flaky`, `tok_capture_fail`, `tok_refund_fail`, `tok_slow` (see [docs/api.md](docs/api.md)).

## Tests

```bash
./mvnw test      # unit tests, no Docker needed
./mvnw verify    # unit + integration tests against PostgreSQL, Redis and Kafka via Testcontainers
```

The suite includes:

- unit tests for money math, pricing, the state machine, retry/backoff and webhook security;
- API tests;
- database transaction and compensation tests;
- concurrent checkout, refund, wallet and ledger race tests;
- Redis cache consistency tests (including transaction-aware eviction);
- Kafka tests (outbox, de-duplication, dead-letter topics);
- webhook retry and backoff tests;
- reconciliation tests;
- an end-to-end regression test across all modules.

See [docs/testing.md](docs/testing.md) for the full list.

CI (`.github/workflows/ci.yml`) runs `./mvnw verify` and builds the Docker image on pushes to
`main` and on pull requests. It can also be started manually on any branch, for example
`gh workflow run CI --ref bug/stock-oversell` to watch a bug branch fail.

## Project layout

```
├── platform-core/  ledger-service/  payment-service/  order-service/
├── refund-service/ notification-service/  admin-service/
├── platform-app/
│   ├── src/main/resources/db/migration/   Flyway migrations (V1–V7)
│   └── src/test/java/...                  integration tests (*IT)
├── docs/                                  architecture, API, testing
├── engineering-tasks/                     long-horizon task specifications
├── docker-compose.yml  Dockerfile  .env.example
└── .github/workflows/ci.yml
```

## Known limitations

These are deliberate scope limits and are documented as engineering tasks:

- No recovery job for checkouts that crash mid-saga (task 03).
- Capture and refund processor calls run inside the DB transaction (task 09).
- Single-relay ordering assumption for the outbox, and no retention jobs (task 06).
- HTTP Basic authentication with BCrypt per request, and plaintext webhook signing secrets
  (task 11).
- Sample tax rates (migration `V7`) are illustrative only, not authoritative rates for any
  jurisdiction.
