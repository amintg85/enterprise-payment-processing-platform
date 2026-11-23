# 04 · Reconcile against processor settlement reports, incrementally

**Area:** payment reconciliation · **Modules:** admin-service, payment-service, ledger-service

## Background

`ReconciliationService` checks internal consistency: ledger balances against entries, balanced
journals, a zero-sum per currency, captures and refunds against journals, and fees. It does not
compare the platform's view with the external processor's. Each run also scans every payment,
refund and ledger entry in one REPEATABLE READ transaction, which will not scale.

## Task

1. Define a settlement file format, for example CSV with
   `processor_reference, type (CAPTURE|REFUND), amount_minor, currency, settled_at`. Add a
   settlement producer to `SimulatedPaymentProcessor` (test-only) so test data can be generated.
2. Add an import endpoint (`POST /api/v1/admin/settlements`) that stores the settlement lines.
3. Extend reconciliation with external checks:
   - captured in the platform but missing from settlement after N days;
   - in settlement but unknown to the platform;
   - amount or currency mismatches.
4. Make reconciliation incremental: reconcile by `created_at` window, persist the high-water
   mark, and support re-running a window.
5. Record findings as separate rows (not one JSON blob) so they can be acknowledged and resolved.

## Expected behaviour

- A clean dataset produces no findings. Each class of mismatch is reported exactly once with
  enough detail to act on.
- A run over the last day's window touches only that window's rows (verify with `EXPLAIN` and the
  index usage).

## Verification

- Integration tests that inject each mismatch type (similar to
  `AdminReportingIT#reconciliationDetectsBalanceDrift`).
- A performance test with ~1M payments shows the incremental run time is independent of total
  history.
