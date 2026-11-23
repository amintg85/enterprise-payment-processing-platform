# Testing

## Running

```bash
./mvnw test       # unit tests only (no Docker needed)
./mvnw verify     # unit + integration tests (needs a running Docker engine)

# one integration class
./mvnw -pl platform-app -am verify -Dit.test=RefundIT -Dtest=NoUnitTests -Dsurefire.failIfNoSpecifiedTests=false
```

- Unit tests (`*Test`) run with Surefire in each module.
- Integration tests (`*IT`) run with Failsafe in `platform-app`, against real PostgreSQL 16,
  Redis 7 and Kafka 3.9 started by Testcontainers. The containers are shared by all test classes
  in the JVM (`TestContainers`), and so is the Spring context. Tests isolate themselves by
  creating their own merchants and customers rather than truncating tables.
- The `test` profile (`platform-app/src/test/resources/application-test.yml`) shortens retry and
  backoff timings so retry behaviour can be observed in seconds.

## What is covered

| Kind | Where | Examples |
|---|---|---|
| Unit | `platform-core` | `MoneyMathTest` (half-up basis points, largest-remainder allocation property test), `RetryAndBackoffTest` |
| Unit | `ledger-service` | `JournalRequestTest`: unbalanced, mixed-currency and single-sided journals rejected |
| Unit | `payment-service` | `PaymentTest` (state machine, refund bounds); `PaymentServiceTest` (Mockito: retries recorded per attempt, declines not retried, outage, wallet rules, idempotent short-circuit) |
| Unit | `order-service` | `PricingCalculatorTest`: exact discount allocation and per-line tax rounding |
| Unit | `notification-service` | `WebhookSecurityTest` (HMAC signing, SSRF rules), `WebhookDeliveryTest` |
| API / security | `ApplicationStartupIT` | Migrations, health, OpenAPI, 401/403 handling |
| API | `PaymentApiIT` | Capture and ledger booking, partial capture, void, declines, retries, idempotent replay and key reuse, validation, merchant isolation, suspended merchant |
| Concurrency | `PaymentConcurrencyIT` | 10 concurrent identical requests give one payment; wallet overdraft race (exactly 5 of 10 succeed); 40 opposing ledger transfers with no deadlock or lost update; duplicate journal reference |
| Concurrent checkout / DB transactions | `CheckoutIT` | No overselling (5 of 12 succeed), coupon limit under concurrency, compensation on payment failure, price-change detection, checkout idempotency, editing rules |
| Redis cache consistency | `CacheConsistencyIT` | Eviction after commit, deferred eviction on rollback, merchant fee, tax rate and coupon invalidation, repopulation |
| Refunds and idempotency | `RefundIT` | Partial and full refunds and ledger effect, bounds, retried request, 10 concurrent refunds, concurrent duplicate key, wallet refund, declined refund |
| Kafka | `EventDeliveryIT` | Outbox → Kafka → signed webhook and receipt; subscription filtering; redelivered events give one webhook; malformed events dead-lettered |
| Webhook retries | `WebhookRetryIT` | Backoff until recovery, DEAD after max attempts, manual retry, unreachable endpoint, deactivation, isolation |
| Reporting / reconciliation | `AdminReportingIT` | Report totals equal the ledger, search filters, audit trail, clean and corrupted reconciliation |
| Regression | `EndToEndRegressionIT` | API-only golden path across all modules with exact numbers |

## Writing new tests

- Extend `IntegrationTestBase`; use `fixtures` for setup and the HTTP helpers for behaviour.
- Use `Concurrency.runConcurrently(n, i -> () -> ...)` for races. It releases all threads at once.
- Use `WebhookTestServer` as a scriptable webhook receiver.
- Use Awaitility for asynchronous assertions, never `Thread.sleep`.
- If a test corrupts shared data to exercise detection logic, restore it in `finally`, as
  `AdminReportingIT` does.
