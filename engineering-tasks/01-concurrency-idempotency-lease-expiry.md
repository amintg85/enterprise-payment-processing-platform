# 01 · Idempotency lease expires while the original request is still running

**Area:** concurrency, race conditions · **Modules:** platform-core, payment-service, ledger-service

## Background

`IdempotencyService` acquires a key with `locked_until = now + lease` (default 30s). If a second
request with the same key arrives after the lease has expired but before the first request
finishes, the second request *takes over* the key and runs the action again (see `acquire`, the
"Lease expired" branch). The lease is never extended while the original request is alive.

For payments, a second line of defence exists: `payments(merchant_id, idempotency_key)` is unique,
and `PaymentService.create` returns the existing payment. Other endpoints are weaker. The wallet
top-up books a journal with reference `customerId:key`. A takeover there leads to
`JOURNAL_ALREADY_POSTED` (409), and the key is then *released*, so the client sees an error for a
request that actually succeeded.

## Reproduction

1. In `application-test.yml`, set `platform.idempotency.lease: PT1S` and
   `platform.payments.simulator.slow-latency: PT3S`.
2. Write an integration test that sends `POST /api/v1/payments` with `paymentToken=tok_slow` and
   key K. Two seconds later, send the same request with key K from a second thread.
3. Observe that both requests execute `PaymentService.create`. Look for two `PAYMENT_CREATED`
   audit entries or two processor authorization calls. Also observe the response the second
   client receives.
4. Repeat with `POST /api/v1/admin/wallets/{customer}/top-ups`. The second request fails with 409,
   and the first request's stored response is lost.

## Expected behaviour

- A request still in progress keeps ownership of its key. A duplicate gets
  `409 IDEMPOTENCY_REQUEST_IN_PROGRESS`, never a second execution.
- A key whose owner really crashed can still be recovered.
- Exactly one response is stored per key, and every replay returns it.

## Possible approaches

- Heartbeat: extend `locked_until` periodically while the action runs, and fence `complete()`
  with an owner token (`UPDATE ... WHERE owner = ?`) so a stale owner cannot overwrite.
- Hold a PostgreSQL advisory lock (`pg_try_advisory_xact_lock`) for the duration, on a dedicated
  connection.
- Make every action idempotent at the domain level (for example, top-up journals keyed by the
  idempotency key alone, returning the existing result).

## Verification

- New integration test(s) reproducing steps 1–4 fail before the change and pass after.
- `PaymentConcurrencyIT` and all idempotency tests still pass.
- Document the chosen guarantee in `docs/architecture.md` ("Idempotency").
