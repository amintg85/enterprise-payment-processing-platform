# 07 · At most one successful payment per order across all entry points

**Area:** duplicate payment prevention · **Modules:** payment-service, order-service

## Background

Checkout protects against duplicate charges in three ways: the order row lock, the deterministic
payment key `checkout:<orderId>:<attempt>`, and request-level idempotency. But
`POST /api/v1/payments` also accepts an optional `orderId`, and nothing links it to the orders
module:

- the order's existence, merchant, amount and status are not validated;
- a merchant integration that calls `/payments` with `orderId=X` *and* calls
  `/orders/X/checkout` charges the customer twice. Both payments are `CAPTURED`.

## Reproduction

```text
POST /api/v1/orders/{X}/checkout                -> order PAID, payment P1 CAPTURED
POST /api/v1/payments {orderId: X, amount: ...} -> payment P2 CAPTURED (no error)
GET  /api/v1/admin/payments?orderId=X           -> two captured payments
```

## Expected behaviour

- A payment that references an order must belong to the same merchant and match the order's
  total and currency.
- At most one payment per order may reach `AUTHORIZED` or `CAPTURED` at a time. A failed payment
  frees the slot for a retry (checkout attempt 2).
- Rejections use a clear error code (for example `ORDER_ALREADY_PAID`).
- The rule holds under concurrency (checkout racing a direct payment).

## Hints

- A partial unique index such as
  `CREATE UNIQUE INDEX ... ON payments(order_id) WHERE status IN ('AUTHORIZED','CAPTURED', ...)`
  enforces the invariant in PostgreSQL. Consider what happens to rows in `CREATED`, and to
  refunded payments.
- Keep the module dependency direction: payment-service must not depend on order-service.
  Consider a port interface implemented in order-service, or an event-based check.

## Verification

- An API test reproducing the double charge fails before the change.
- A concurrency test: checkout and direct payment race for the same order, and exactly one wins.
- `CheckoutIT` still passes, including the retry-after-decline scenario.
