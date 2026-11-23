# 03 · Recover checkouts stuck in CHECKOUT_IN_PROGRESS

**Area:** database transaction consistency · **Modules:** order-service, payment-service, admin-service

## Background

Checkout is a three-step saga (see `CheckoutService`):

1. tx 1 reserves stock and the coupon and marks the order `CHECKOUT_IN_PROGRESS`.
2. The payment is created and captured outside any transaction.
3. tx 2 marks the order `PAID`, or releases the reservations.

If the JVM dies, or tx 2 fails, between steps 1 and 3, the order stays `CHECKOUT_IN_PROGRESS`
forever. Stock and the coupon redemption stay reserved, and the customer can't retry (the order
is not editable). The payment may even be `CAPTURED`. `OperationsService` counts these orders
(`checkoutsStuckOver15Minutes`), but nothing repairs them.

## Reproduction

1. In a test, use a spy or `@MockitoSpyBean` on `CheckoutTransactions` so that `complete(...)`
   throws once.
2. Call `POST /api/v1/orders/{id}/checkout`. The response is 500.
3. Observe: `orders.status = CHECKOUT_IN_PROGRESS`, stock decremented, a `payments` row
   `CAPTURED` with `order_id` set, and a merchant ledger balance credited.
4. A second checkout attempt returns `409 ORDER_NOT_CHECKOUTABLE`.

## Expected behaviour

- A recovery job finds orders `CHECKOUT_IN_PROGRESS` older than a threshold. It finds the payment
  through the deterministic key `checkout:<orderId>:<attempt>` and decides:
  - payment `CAPTURED`: mark the order `PAID` and emit `order.paid`;
  - payment `FAILED`, or no payment: release stock and coupon and mark `PAYMENT_FAILED`;
  - payment still `CREATED` or `AUTHORIZED`: resolve the payment first (capture or void), with
    care, since a request may still be in flight.
- Recovery is idempotent and safe to run on several instances (`FOR UPDATE SKIP LOCKED`).
- No double release of stock or coupon redemptions.

## Verification

- Integration tests for each branch of the decision table, including concurrent recovery runs.
- The ops summary drops to 0 stuck checkouts after recovery.
- Reconciliation stays clean.
