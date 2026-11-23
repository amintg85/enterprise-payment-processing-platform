# 06 · Per-aggregate ordering with multiple outbox relays, and outbox/dedup retention

**Area:** Kafka event processing · **Modules:** platform-core (outbox), notification-service

## Background

`OutboxPublisher` claims rows with `FOR UPDATE SKIP LOCKED` in `created_at` order. With **one**
instance, the events of an aggregate are published in order. With **several** instances, instance
A can claim `payment.authorized` while instance B, skipping A's locked rows, publishes the later
`payment.captured` of the same payment first. Consumers then see events out of order. Kafka
preserves order only per partition *and* per producer send order.

Two tables also grow forever:

- `outbox_events` (published rows are never deleted);
- `processed_events` (needed for de-duplication, but only for a bounded window).

## Reproduction (ordering)

1. Start two application instances against the same database and Kafka (for example two
   `SpringApplication` contexts in one test, or `docker compose up --scale app=2` with different
   ports).
2. Create many automatic-capture payments with `tok_flaky` so their events are spread over time.
3. Consume `payments.events` and check, per `aggregateId`, that `payment.authorized` always comes
   before `payment.captured`.

## Expected behaviour

- Per-aggregate order is preserved regardless of the number of relays.
- Outbox rows are deleted, or archived, after publication plus a grace period.
- `processed_events` entries expire after a configurable window longer than the maximum
  redelivery delay. Document that window as the de-duplication guarantee.

## Possible approaches

- Partition the relay work by `hash(aggregate_id) % N` with a lease per partition.
- Only claim the *oldest unpublished* row per aggregate (`DISTINCT ON (aggregate_id)`).
- Consumers tolerate reordering by checking the aggregate version in the payload.

## Verification

- A multi-instance ordering test (above) that fails before the change.
- Retention jobs covered by integration tests, including running concurrently on two instances.
