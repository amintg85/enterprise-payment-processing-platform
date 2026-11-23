# API

The OpenAPI 3 document is generated from the code. The live versions are:

- Swagger UI: http://localhost:8080/swagger-ui.html
- JSON: http://localhost:8080/v3/api-docs

This page summarises the conventions and endpoints.

## Conventions

- **Authentication:** HTTP Basic. Admin users come from bootstrap configuration; merchant users
  are created by `POST /api/v1/admin/merchants`.
- **Amounts** are integers in minor units (`amountMinor: 1999` = 19.99 USD). Currencies are
  ISO-4217 codes; `USD`, `EUR` and `GBP` are enabled by default.
- **Idempotency:** `POST /payments`, `POST /payments/{id}/refunds`, `POST /orders/{id}/checkout`
  and `POST /admin/wallets/{customerId}/top-ups` require an `Idempotency-Key` header (max 255
  characters).

  | Situation | Response |
  |---|---|
  | Retry with the same key and body | Original status and body, plus header `Idempotent-Replayed: true` |
  | Same key, different body | `422 IDEMPOTENCY_KEY_REUSED` |
  | Same key while the first request is still running | `409 IDEMPOTENCY_REQUEST_IN_PROGRESS` (retry later) |

- **Errors** are RFC 9457 `application/problem+json`, with a machine-readable `code`:

  ```json
  {"type":"about:blank","title":"Unprocessable Entity","status":422,
   "detail":"Refund of 1001 exceeds refundable amount 1000","code":"REFUND_EXCEEDS_CAPTURED"}
  ```

- **Merchant scoping:** merchant users can only see their own resources. Other merchants'
  resources return `404`. Admins may pass `merchantId` explicitly.
- **Pagination:** list endpoints take `page` and `size` and return
  `{items, page, size, totalElements, totalPages}`.

## Endpoints

### Payments (merchant)

| Method | Path | Notes |
|---|---|---|
| POST | `/api/v1/payments` | Body: `customerId, amountMinor, currency, method (CARD\|WALLET), paymentToken, captureMode (AUTOMATIC\|MANUAL), orderId?`. Returns `201` with the payment; a declined payment is `201` with `status: FAILED`. |
| GET | `/api/v1/payments` | Filters: `status, method, customerId, from, to` |
| GET | `/api/v1/payments/{id}` | |
| GET | `/api/v1/payments/{id}/attempts` | Every processor attempt, including retried transient errors |
| POST | `/api/v1/payments/{id}/capture` | Optional `{amountMinor}` for partial capture (once only) |
| POST | `/api/v1/payments/{id}/void` | `AUTHORIZED` only |

Simulated processor tokens: `tok_visa` (approve), `tok_decline`, `tok_insufficient`,
`tok_unavailable` (always transient), `tok_flaky` (2 transient failures, then success),
`tok_capture_fail`, `tok_refund_fail`, `tok_slow`.

### Refunds (merchant)

| Method | Path | Notes |
|---|---|---|
| POST | `/api/v1/payments/{id}/refunds` | `{amountMinor?, reason?}`; omit the amount for a full refund of what remains |
| GET | `/api/v1/payments/{id}/refunds` | Refund history |
| GET | `/api/v1/refunds/{id}` | |

### Catalog, orders and checkout (merchant)

| Method | Path | Notes |
|---|---|---|
| POST / GET | `/api/v1/products` | |
| GET / PATCH | `/api/v1/products/{id}` | PATCH evicts the product cache after commit |
| POST | `/api/v1/products/{id}/stock-adjustments` | `{delta}` |
| POST / GET | `/api/v1/coupons` | `PERCENT` (value in basis points) or `FIXED_AMOUNT` (minor units) |
| POST | `/api/v1/coupons/{id}/deactivate` | |
| POST / GET | `/api/v1/orders` | `{customerId, currency, taxRegion}` |
| GET | `/api/v1/orders/{id}` | Items with per-line discount and tax |
| POST | `/api/v1/orders/{id}/items` | `{productId, quantity}`; adding the same product increments its quantity |
| DELETE | `/api/v1/orders/{id}/items/{itemId}` | |
| PUT / DELETE | `/api/v1/orders/{id}/coupon` | `{code}` |
| POST | `/api/v1/orders/{id}/checkout` | `{paymentMethod, paymentToken, expectedTotalMinor?}`. Errors: `409 OUT_OF_STOCK`, `409 PRICE_CHANGED`, `422 COUPON_EXHAUSTED`. A failed payment returns `200` with `status: PAYMENT_FAILED`. |

### Ledger (merchant)

| Method | Path |
|---|---|
| GET | `/api/v1/ledger/balances` |
| GET | `/api/v1/ledger/accounts/{id}` |
| GET | `/api/v1/ledger/accounts/{id}/entries` |

### Webhooks (merchant)

| Method | Path | Notes |
|---|---|---|
| POST | `/api/v1/webhooks/endpoints` | `{url, eventTypes[]}` (empty means all). Unknown types are rejected with `400 INVALID_EVENT_TYPE`. The response contains `signingSecret` once. |
| GET | `/api/v1/webhooks/endpoints` | |
| POST | `/api/v1/webhooks/endpoints/{id}/deactivate` | |
| GET | `/api/v1/webhooks/deliveries` | Filter: `status` |
| POST | `/api/v1/webhooks/deliveries/{id}/retry` | `DEAD` deliveries only |

Webhook requests carry these headers: `X-Webhook-Event-Id`, `X-Webhook-Delivery-Id`,
`X-Webhook-Timestamp`, and `X-Webhook-Signature: v1=<hex HMAC-SHA256(secret, timestamp + "." + body)>`.

Event types: `payment.authorized`, `payment.captured`, `payment.failed`, `payment.voided`,
`refund.succeeded`, `refund.failed`, `order.paid`, `order.payment_failed`.

### Reports

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v1/reports/merchants/{merchantId}/summary?from=&to=` | Merchants may read their own report |

### Admin (ADMIN role)

| Method | Path |
|---|---|
| POST / GET | `/api/v1/admin/merchants` |
| GET / PATCH | `/api/v1/admin/merchants/{id}` (`feeBps`, `status`) |
| GET | `/api/v1/admin/payments` (all filters, plus `merchantId, orderId, currency, minAmountMinor, maxAmountMinor, sort, direction`) |
| GET | `/api/v1/admin/payments/{id}` (attempts, refunds, capture ledger entries) |
| POST / GET | `/api/v1/admin/reconciliation/runs`, `GET .../{id}` |
| GET | `/api/v1/admin/audit-logs` (`actor, action, entityType, entityId, merchantId, from, to`) |
| GET | `/api/v1/admin/ops/summary`, `/api/v1/admin/ops/dead-letters` |
| GET / PUT | `/api/v1/admin/tax-rates` |
| POST / GET | `/api/v1/admin/wallets/{customerId}/top-ups`, `/api/v1/admin/wallets/{customerId}` |
