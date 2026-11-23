# 02 · Failed cache evictions leave stale prices until TTL

**Area:** Redis cache invalidation · **Modules:** platform-app (`CacheConfig`), order-service, platform-core

## Background

`CacheConfig` installs `LoggingCacheErrorHandler`, so Redis errors are logged and treated as
misses. That's good for availability, but an eviction that fails after a successful database
commit is lost silently. The cache then serves the old `ProductView` (and therefore the old
price) or the old `MerchantSnapshot` (the old fee) until the TTL expires (`PT10M` by default).

Eviction is also tied to the code path. Any write that bypasses `CatalogService.update`, such as
a bulk SQL import, a future batch job or a manual fix, leaves stale entries behind.

## Reproduction

1. Start the stack (`docker compose up -d postgres redis kafka`) and run the app.
2. Create a product and add it to an order. The product is now cached.
3. Pause Redis (`docker compose pause redis`). Update the price via
   `PATCH /api/v1/products/{id}`. The request succeeds, and the eviction error is logged.
4. Unpause Redis. Add the product to a new order: the line uses the **old** price.
   `CheckoutTransactions.begin` refreshes prices from the same cache, so checkout charges the old
   price too.

For an automated reproduction, use Testcontainers' `REDIS.getDockerClient().pauseContainerCmd(...)`
around the update.

## Expected behaviour

- After a committed price change, no checkout may charge the previous price. Bounded staleness
  is acceptable for catalog *display*, but not for charging.
- Redis unavailability must not make writes fail.

## Possible approaches

- Version-stamp cached values (`products.version`) and validate on the money path. For example,
  checkout reads the authoritative price from PostgreSQL, while browsing uses the cache.
- Record failed evictions in a table or outbox and retry them asynchronously. Or publish
  invalidations via Kafka so they are durable.
- Short TTL plus a background refresh for hot keys.

## Verification

- An integration test that pauses Redis during the update and asserts the next checkout uses the
  new price.
- `CacheConsistencyIT` remains green.
- Document the consistency contract per cache in `docs/architecture.md`.
