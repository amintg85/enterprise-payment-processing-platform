# 10 · Support zero- and three-decimal currencies end to end

**Area:** cross-module regressions · **Modules:** all

## Background

Amounts are integer minor units everywhere. The supported currencies (`USD`, `EUR`, `GBP`) all
have 2 decimal places, and several places implicitly rely on that:

- `platform.payments.max-amount-minor` is a single number for every currency;
- fixed-amount coupons, `min_order_minor` and tax rounding assume 1 minor unit ≈ 0.01;
- reports and API docs describe amounts as "cents";
- the simulator and tests hard-code USD.

Adding `JPY` (0 decimals) and `KWD` (3 decimals) touches the payment, order, refund, ledger,
admin and notification modules.

## Task

1. Make the supported currency set and per-currency limits configurable (`max-amount` in major
   units, converted using `java.util.Currency#getDefaultFractionDigits`).
2. Validate fixed coupons and minimum order amounts in the order's currency.
3. Ensure reports group by currency and never sum across currencies (they currently group by
   currency; keep that guarantee under test).
4. Add currency-aware formatting helpers for any human-readable output (notifications).
5. Add tests for JPY and KWD covering checkout, refund, report and reconciliation.

## Regression risk

This change touches validation shared by checkout and direct payments, so existing USD flows
must not change. Run the full `EndToEndRegressionIT` and compare the numbers.

## Verification

- New parameterised integration tests per currency.
- No change in USD behaviour (the existing suite is green).
