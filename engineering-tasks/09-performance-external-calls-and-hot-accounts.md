# 09 · External calls inside DB transactions and hot ledger rows

**Area:** performance problems · **Modules:** payment-service, refund-service, ledger-service

## Background

Two throughput limits are visible in the code.

**External calls under locks.** `PaymentTransactions.capture`, `voidPayment` and
`RefundService.refund` call the processor, with retries, *inside* the database transaction that
holds the payment row lock and a pooled connection. With a real network processor (100–2000 ms)
and the default pool of 20 connections, a burst of captures exhausts the pool, and unrelated
requests block on `connection-timeout`. The authorization path already avoids this: it calls the
processor between two short transactions.

**Hot accounts.** Every card capture debits the single `PLATFORM_CLEARING` row and credits the
single `PLATFORM_FEES` row per currency, under `FOR UPDATE`. All captures platform-wide are
serialized on these two rows, no matter which merchant they belong to.

## Reproduction

1. In `application-test.yml`, set `platform.payments.simulator.slow-latency: PT1S`.
2. Fire 50 concurrent `tok_slow` card payments (see `Concurrency.runConcurrently`) and measure
   wall time and Hikari pool wait (`hikaricp.connections.pending` metric).
3. Separately, fire 200 concurrent wallet payments for different merchants (no processor latency)
   and observe lock waits on `ledger_accounts` (`pg_stat_activity`, `wait_event_type = 'Lock'`).

## Expected behaviour

- No database connection or row lock is held while waiting on the processor. Correctness
  (no double capture, no over-refund) must be preserved. Consider intermediate states such as
  `CAPTURE_PENDING` and recovery for crashes between steps.
- Platform account contention is removed or bounded. Options include sharded sub-accounts
  (`PLATFORM_CLEARING#0..N`) with reconciliation summing the shards, or booking platform legs
  asynchronously from an append-only table while keeping the zero-sum invariant checkable.

## Verification

- A load test before and after, with numbers recorded in the PR.
- All concurrency and reconciliation tests stay green, and `LedgerIntegrityService` still reports
  no drift.
