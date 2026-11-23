# 08 · Retry-After, endpoint circuit breaking and delivery-time SSRF checks

**Area:** webhook retry behaviour · **Modules:** notification-service

## Background

`WebhookDispatcher` retries every non-2xx response with exponential backoff and jitter. Three gaps:

1. **`Retry-After` is ignored.** A receiver answering `429` or `503` with `Retry-After: 120` is
   retried on the platform's own schedule, which may be much sooner.
2. **No per-endpoint circuit breaking.** If an endpoint is down, each of its deliveries burns its
   own attempt budget independently, and the dispatcher keeps spending HTTP timeouts
   (`read-timeout`) on it. With many queued deliveries this starves healthy endpoints, because
   the batch is processed sequentially.
3. **SSRF is checked only at registration** (`WebhookUrlValidator`). A hostname that later
   resolves to `127.0.0.1` or `169.254.169.254` (DNS rebinding) is called at delivery time.

## Reproduction

- (1) Configure `WebhookTestServer` to return `429` with `Retry-After: 30`. Observe the next
  attempt arriving after about 0.2s with the test profile's backoff.
- (2) Register 3 endpoints that always time out (a server that sleeps longer than
  `read-timeout`) and 1 healthy endpoint. Create 50 events. Measure delivery latency for the
  healthy endpoint.
- (3) Unit-test the dispatcher with a resolver that returns a public IP at registration and a
  loopback IP at delivery.

## Expected behaviour

- `Retry-After`, in seconds or as an HTTP date, is honoured with an upper bound.
- After N consecutive failures an endpoint is "open": its deliveries are postponed, not attempted
  and not charged against their budget. The endpoint is probed again later.
- The resolved address is validated at connect time and redirects are not followed.
- Deliveries to healthy endpoints are not delayed by unhealthy ones (consider parallel sending
  with per-endpoint concurrency limits).

## Verification

- New tests for each behaviour. `WebhookRetryIT` stays green.
- Metrics for open circuits and postponed deliveries.
