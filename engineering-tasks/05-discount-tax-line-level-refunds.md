# 05 · Line-level partial refunds with proportional tax and discount

**Area:** discount and tax calculations · **Modules:** order-service, refund-service, payment-service

## Background

`PricingCalculator` allocates the order discount across lines (largest remainder) and computes
tax per line on the discounted amount. Refunds, however, are amount-only
(`POST /payments/{id}/refunds {amountMinor}`). Returning one item from an order requires the
merchant to work out the right amount by hand, including that line's share of the discount and
its tax. Nothing records which items were refunded, and stock is not returned.

## Task

Add `POST /api/v1/orders/{orderId}/returns` with `[{itemId, quantity}]`:

- Compute the refund amount per returned unit from the stored line figures (`discount_minor`,
  `tax_minor`, `line_total_minor`). Rounding must make a full return of every unit sum *exactly*
  to the original `total_minor`. Partial-quantity returns must never over-refund. Decide and
  document how remainders are distributed.
- Create the refund through `RefundService` (same idempotency and concurrency guarantees).
- Record returned quantities per item, reject returning more than was bought, and restock.
- Emit `order.items_returned`.

## Edge cases to cover in tests

- A 3-unit line with a discount share that doesn't divide evenly (for example 1000 split 334/333/333).
- An exempt line next to a taxed line.
- Returning all items equals the payment's captured amount, so the payment ends `REFUNDED`.
- Concurrent return requests for the same item.
- A fixed coupon that discounted the whole order to 0, where there's nothing to refund.

## Verification

- Unit tests on the pure allocation function (property-style: sum of all unit refunds ==
  order total).
- Integration tests through the API. Reconciliation stays clean.
