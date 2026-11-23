# Engineering tasks

Long-horizon engineering tasks grounded in this codebase. Each one describes a real limitation of
the current implementation, or a regression scenario reproducible on a dedicated branch, along
with reproduction steps, expected behaviour and how to verify a solution.

`main` is always green: `./mvnw verify` passes. Nothing on `main` is broken on purpose. Known
limitations on `main` are documented trade-offs (most are also mentioned in code comments) and
are listed below as improvement tasks.

## Task index

| #  | Area | Task | Kind |
|----|------|------|------|
| 01 | Concurrency | [Idempotency lease expires while the original request is still running](01-concurrency-idempotency-lease-expiry.md) | limitation |
| 02 | Redis cache | [Failed cache evictions leave stale prices until TTL](02-cache-failed-eviction-staleness.md) | limitation |
| 03 | DB consistency | [Recover checkouts stuck in CHECKOUT_IN_PROGRESS](03-db-consistency-stuck-checkouts.md) | limitation |
| 04 | Reconciliation | [Reconcile against processor settlement reports, incrementally](04-reconciliation-settlement-and-incremental.md) | feature |
| 05 | Discount & tax | [Line-level partial refunds with proportional tax and discount](05-discount-tax-line-level-refunds.md) | feature |
| 06 | Kafka | [Per-aggregate ordering with multiple outbox relays, and outbox/dedup retention](06-kafka-outbox-ordering-and-retention.md) | limitation |
| 07 | Duplicate payments | [At most one successful payment per order across all entry points](07-duplicate-payment-per-order.md) | limitation |
| 08 | Webhooks | [Retry-After, endpoint circuit breaking and delivery-time SSRF checks](08-webhook-retry-policy-and-ssrf.md) | limitation |
| 09 | Performance | [External calls inside DB transactions and hot ledger rows](09-performance-external-calls-and-hot-accounts.md) | limitation |
| 10 | Cross-module | [Support zero- and three-decimal currencies end to end](10-cross-module-currency-exponents.md) | feature |
| 11 | Security / perf | [Replace per-request BCrypt with hashed API keys; encrypt webhook secrets](11-security-api-keys-and-secret-encryption.md) | limitation |
| 12 | Performance | [Report and search queries at scale](12-performance-reporting-queries.md) | limitation |

## Reproducible regression branches

Each `bug/*` branch is `main` plus one commit that introduces a realistic regression. The commit
message says what was changed. On each branch the listed test fails, and it passes on `main`.
These are for "find and fix the regression" exercises. Do not merge them.

| Branch | Regression introduced | Failing test(s) | Observed failure |
|--------|----------------------|-----------------|------------------|
| `bug/stock-oversell` | Stock reservation rewritten as read-then-update, ignoring the update count | `CheckoutIT#concurrentCheckoutsNeverOversellStock` | 12 orders paid for 5 units in stock |
| `bug/refund-race` | Refund flow loads the payment without a row lock | `RefundIT#concurrentRefundsNeverExceedCapturedAmount` | Fewer than the expected 3 refunds succeed (the count varies by timing); the others fail with optimistic-lock conflicts instead of a clear business error |
| `bug/stale-product-cache` | Product update no longer evicts the product cache | `CacheConsistencyIT#productPriceUpdateIsVisibleToTheNextOrder`, `CacheConsistencyIT#evictionIsDeferredUntilCommitAndSkippedOnRollback`, `CheckoutIT#priceChangeBetweenCartAndCheckoutIsDetected` | Cache entry survives the price change, so checkout also misses the price change (200 instead of 409 `PRICE_CHANGED`) |
| `bug/tax-before-discount` | Line tax computed on the pre-discount amount | `PricingCalculatorTest` (2 tests), `CheckoutIT#checkoutAppliesDiscountAndTaxExactlyAndCapturesPayment` | Tax 726 instead of 616. In a full `./mvnw verify` the unit tests fail first, so the integration tests do not run |
| `bug/webhook-extra-attempt` | Off-by-one in the webhook attempt budget | `WebhookRetryIT#deliveryIsMarkedDeadAfterMaxAttemptsAndCanBeRetriedManually` | 5 attempts instead of 4 |

These results were checked by running the listed tests on each branch, locally and in CI
(`gh workflow run CI --ref <branch>`): each fails there and passes on `main`. In CI no tests
other than the listed ones failed. On `bug/tax-before-discount` that covers only the unit tests,
because the build stops before the integration tests.

Note on `bug/refund-race`: the `@Version` column on `payments` stops the race from over-refunding.
The bug shows up as spurious conflicts instead. A good fix restores the lock rather than retrying.

## How to verify any task

```bash
./mvnw verify                                  # full suite (needs Docker for Testcontainers)
./mvnw -pl platform-app -am verify -Dit.test=CheckoutIT -Dtest=NoUnitTests -Dsurefire.failIfNoSpecifiedTests=false
```

A solution should add tests that fail before the change and pass after it, keep the existing
suite green, and update `docs/` where behaviour changes.
