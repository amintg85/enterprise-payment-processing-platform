# 12 · Report and search queries at scale

**Area:** performance problems · **Modules:** admin-service, payment-service

## Background

- `MerchantReportService` aggregates directly over `payments` for every request. There is an
  index on `(merchant_id, created_at)`, but large merchants still aggregate millions of rows per
  call, and nothing caches the result.
- `GET /api/v1/admin/payments` builds dynamic `Specification` filters. Filters on `customer_id`,
  `currency` or amount ranges without `merchant_id` have no supporting index, and `count(*)` for
  pagination runs on every page.
- `GET /api/v1/admin/audit-logs` filtered by `actor` or `action` has no index.

## Reproduction

1. Seed roughly 2 million payments across 50 merchants (a SQL `generate_series` script is fine;
   keep the ledger consistent or seed the payments table only for this exercise).
2. Run `EXPLAIN (ANALYZE, BUFFERS)` for:
   - the report query for the largest merchant over 90 days;
   - `/admin/payments?customerId=...`;
   - `/admin/payments?status=FAILED&from=...` sorted by `createdAt`.
3. Record p50/p95 latencies through the API.

## Expected behaviour

- The merchant report for 90 days returns in under 200 ms for the largest merchant. Consider a
  daily rollup table maintained from events or a scheduled job, with today's partial day
  computed live.
- Admin search uses keyset pagination for deep pages and avoids exact counts when not needed.
- New indexes come with migrations and justification (show the plans before and after).

## Verification

- Plans and timings recorded in the PR.
- `AdminReportingIT` stays green, and rollup totals equal the live aggregation in a dedicated
  test.
