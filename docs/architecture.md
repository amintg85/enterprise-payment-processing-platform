# Architecture

## Style: modular monolith

The platform is one deployable Spring Boot application built from eight Maven modules. Module
boundaries are enforced by the Maven dependency graph: a module can only use classes from modules
it declares as dependencies, so cycles are impossible.

```
                       ┌──────────────┐
                       │ platform-app │  boot class, security, Redis/Kafka/OpenAPI config,
                       └──────┬───────┘  Flyway migrations, integration tests
        ┌──────────┬──────────┼───────────┬──────────────┬──────────────┐
        ▼          ▼          ▼           ▼              ▼              ▼
  admin-service  order-   refund-   notification-   payment-       ledger-
   (reports,     service  service      service       service        service
   reconcile)       │        │      (Kafka, hooks)      │              │
        │           └──►payment◄┘          │            └──►ledger     │
        └──► payment, refund, ledger,      │                           │
             notification                  ▼                           ▼
                                   ┌──────────────────────────────────────┐
                                   │ platform-core (shared kernel)        │
                                   │ Money, errors, idempotency, outbox,  │
                                   │ audit, merchants, security principal │
                                   └──────────────────────────────────────┘
```

Why not six deployable services: separate services would add network hops, distributed
transactions and six databases without adding anything to what this project is meant to show.
Every module reaches other modules through a narrow service API (for example
`PaymentRefundSupport` and `LedgerService.post`), so splitting the monolith into services later
is itself a realistic engineering task.

Within a module, packages are layered:

| package        | contents                                                        |
|----------------|-----------------------------------------------------------------|
| `api`          | REST controllers and request/response records                   |
| `domain`       | JPA entities with behaviour, enums, domain exceptions           |
| `service`      | application services; transaction boundaries live here          |
| `persistence`  | Spring Data repositories, native SQL for locking and atomic ops |
| `integration`  | adapters to external systems (processor, webhook HTTP client)   |
| `config`       | `@ConfigurationProperties` and module-specific beans            |

## Data and consistency

PostgreSQL is the system of record. All schema changes are Flyway migrations
(`platform-app/src/main/resources/db/migration`), and Hibernate runs with `ddl-auto=validate`.

Money is always an integer number of minor units plus an ISO-4217 code. There is no floating
point anywhere. Basis-point percentages round half-up (`MoneyMath`).

### Double-entry ledger

Every money movement is a balanced journal (`journal_entries` plus `ledger_entries`). The balance
convention is uniform: `balance = credits - debits`. So the sum of all balances in a currency is
always zero, and reconciliation checks that.

| Event          | Debit                          | Credit                                       |
|----------------|--------------------------------|----------------------------------------------|
| Wallet top-up  | PLATFORM_CLEARING              | CUSTOMER_WALLET                              |
| Card capture   | PLATFORM_CLEARING (amount)     | MERCHANT (amount - fee), PLATFORM_FEES (fee) |
| Wallet capture | CUSTOMER_WALLET (amount)       | MERCHANT (amount - fee), PLATFORM_FEES (fee) |
| Refund         | MERCHANT (amount)              | PLATFORM_CLEARING or CUSTOMER_WALLET         |

Fees are not returned on refunds.

Concurrency guarantees in `LedgerService.post`:

1. `(reference_type, reference_id)` is unique, so a capture or refund can be booked only once,
   even under concurrent attempts.
2. Account rows are locked with `SELECT ... FOR UPDATE ORDER BY id` before any balance changes.
   The global lock order prevents deadlocks between opposing transfers.
3. Account ids are resolved with scalar queries, so the locking query never returns a stale
   entity that is already in the persistence context.
4. `CUSTOMER_WALLET` accounts may not go negative. The application rejects it with
   `INSUFFICIENT_FUNDS`, and a `CHECK` constraint backs that up.

### Payment state machine

```
CREATED ─► AUTHORIZED ─► CAPTURED ─► PARTIALLY_REFUNDED ─► REFUNDED
   │           ├─► VOIDED     └──────────────────────────────►┘
   └► FAILED   └─► FAILED (automatic capture failed)
```

`PaymentService.create` is deliberately not transactional:

1. tx 1: insert the payment as `CREATED`. A unique `(merchant_id, idempotency_key)` backs up
   idempotency.
2. No tx: authorize with the processor, retrying transient errors with exponential backoff. Every
   attempt is recorded.
3. tx 2: lock the row, apply the outcome, write the outbox event.
4. For automatic capture, tx 3 locks the payment, calls the processor capture, posts the ledger
   journal, and writes the outbox event. If an automatic card capture fails, the authorization is
   voided on a best-effort basis so the customer's funds are not left on hold. The attempt is
   recorded either way.

Known trade-off: the capture and refund processor calls run inside the database transaction (see
`engineering-tasks/09-performance-external-calls-and-hot-accounts.md`).

### Refunds

`RefundService.refund` locks the payment row (`PaymentRefundSupport.lockForRefund`). The
duplicate-key lookup, the refundable-amount check, the ledger posting and the payment update all
happen while that lock is held. So concurrent refunds can never exceed the captured amount, and
two identical requests can never both succeed.

### Checkout (saga with compensation)

1. tx 1 (`CheckoutTransactions.begin`): lock the order, refresh prices from the catalog,
   re-price, and optionally compare with the client's `expectedTotalMinor`. Then reserve stock
   with atomic conditional `UPDATE ... WHERE stock_quantity >= :qty`, in product-id order. Then
   redeem the coupon with an atomic conditional `UPDATE`, and mark the order
   `CHECKOUT_IN_PROGRESS`.
2. Create and capture the payment. The idempotency key is `checkout:<orderId>:<attempt>`.
3. tx 2 (`complete`): mark `PAID`, or release the stock and coupon and mark `PAYMENT_FAILED`.

A crash between steps 1 and 3 leaves the order `CHECKOUT_IN_PROGRESS` with stock reserved. The
ops summary counts such orders, but nothing recovers them automatically yet (engineering task 03).

### Pricing

`PricingCalculator` is pure and deterministic:

1. Line gross is unit price × quantity.
2. The coupon discount applies to the subtotal: percent coupons round half-up, fixed coupons are
   capped at the subtotal. A coupon gives no discount below its minimum order amount.
3. The discount is allocated to lines in proportion to their gross, using the largest-remainder
   method.
4. Tax is computed per line on the discounted amount and rounded half-up.
5. Total = subtotal - discount + tax.

## Idempotency

`IdempotencyService` provides request-level idempotency for every money-moving POST (payments,
refunds, checkout, wallet top-ups):

- The key is scoped per merchant (checkout: per merchant and order) and stored with a SHA-256 hash
  of the request body. Ownership is checked *before* the idempotency store is consulted, so a
  stored response is never replayed to another merchant.
- The key is acquired in its own transaction with `INSERT ... ON CONFLICT DO NOTHING`.
- A replay of a completed request returns the stored response with `Idempotent-Replayed: true`.
- The same key with a different body returns `422 IDEMPOTENCY_KEY_REUSED`.
- A concurrent duplicate while the first request is still running returns
  `409 IDEMPOTENCY_REQUEST_IN_PROGRESS`.
- If the action fails, the key is released so the client can retry.
- A lease (`locked_until`) lets a crashed request's key be taken over.

Domain-level unique constraints (payments, refunds, journals) are the second line of defence.

## Asynchronous processing

### Transactional outbox

Services write events to `outbox_events` in the same transaction as the state change.
`OutboxPublisher` polls with `FOR UPDATE SKIP LOCKED` and publishes to Kafka (`acks=all`,
idempotent producer), keyed by aggregate id. Delivery is at-least-once. A failed send stops the
batch, which preserves order within a single publisher.

Topics: `payments.events`, `refunds.events`, `orders.events`, each with a `.DLT` dead-letter
topic. Every event uses the `EventEnvelope` JSON format.

### Notification consumer

`PlatformEventListener` hands each record to `EventRoutingService`, which in one transaction:

1. Inserts `(consumer, eventId)` into `processed_events`. If the row already exists, the event is
   a duplicate and is skipped.
2. Creates one `webhook_deliveries` row per active, subscribed endpoint (unique per endpoint and
   event).
3. Records a customer notification for receipt-type events (the sender only logs).

Error handling (`KafkaConsumerConfig`) retries in place with exponential backoff, then publishes
to `<topic>.DLT`. `InvalidEventException` (malformed JSON, missing fields) is not retryable.
`DeadLetterListener` stores dead letters for the admin API.

### Webhook delivery

`WebhookDispatcher` works in three steps:

1. Claim due rows with `FOR UPDATE SKIP LOCKED` and push them forward by a lease.
2. POST outside any transaction. Each request is signed
   (`X-Webhook-Signature: v1=HMAC_SHA256(secret, timestamp + "." + body)`) and carries the event
   id, delivery id and timestamp headers.
3. Record the outcome. Failures are rescheduled with exponential backoff plus jitter until
   `max-attempts`, then marked `DEAD`. Merchants can re-queue `DEAD` deliveries.

Webhook URLs are checked for SSRF at registration: https only, and no loopback, private,
link-local or unique-local targets. Development flags relax both checks.

## Caching (Redis)

| Cache       | Key                   | Contents                       | Evicted by                        |
|-------------|-----------------------|--------------------------------|-----------------------------------|
| `products`  | product id            | `ProductView` (no stock)       | product update                    |
| `coupons`   | `merchantId:CODE`     | `CouponView` (no redemptions)  | coupon create/deactivate          |
| `tax-rates` | region                | `TaxRateTable`                 | tax rate upsert                   |
| `merchants` | merchant id           | `MerchantSnapshot` (fee, status) | merchant update                 |

Volatile counters (stock, coupon redemptions) are never cached. They change atomically in
PostgreSQL.

The cache manager is transaction-aware: puts and evictions are applied after commit. This avoids
two problems: the "evict, then a concurrent reader re-caches the old row" race, and evicting for
an update that later rolls back.

Each cache uses a typed JSON serializer, so no polymorphic type information is stored. Redis
errors are logged and treated as cache misses, which trades possible staleness (after a failed
eviction) for availability.

## Security

- Stateless HTTP Basic authentication against `platform_users` (BCrypt).
- `ADMIN` can use `/api/v1/admin/**`, the sensitive actuator endpoints, and any merchant's data
  for reads.
- `MERCHANT` is limited to its own resources. Controllers resolve the scope through
  `CurrentActor`, and services check ownership. Someone else's resource returns `404`, so its
  existence isn't revealed.
- Errors are RFC 9457 problem details with a stable `code`. Unexpected errors return a generic
  500 without internals.
- Secrets come from the environment. Nothing secret is committed (`.env.example` holds
  placeholders only).

## Observability

- Actuator: `health` (public; liveness and readiness probes), `info`, `metrics`, `prometheus`.
  Everything except health and info requires the admin role.
- Custom counters: `payments.created`, `payments.failed`, `events.routed`, `events.duplicates`,
  `webhooks.delivered`, `webhooks.retry_scheduled`, `webhooks.dead`, `kafka.dead_letters`,
  `reconciliation.runs`.
- `GET /api/v1/admin/ops/summary` reports the outbox backlog and age of the oldest unpublished
  event, webhook deliveries by status, dead letters, recent payment failures, stuck checkouts,
  and in-flight idempotency keys.
