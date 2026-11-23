# 11 · Replace per-request BCrypt with hashed API keys; encrypt webhook secrets

**Area:** security, performance · **Modules:** platform-core, platform-app, notification-service

## Background

- Authentication is stateless HTTP Basic, so every request runs a BCrypt verification
  (strength 10, tens of milliseconds of CPU). Under load this is a significant share of request
  CPU. Using passwords as long-lived API credentials is also not what merchants expect.
- Webhook signing secrets are stored in plaintext in `webhook_endpoints.secret`. A database read
  (a backup leak, or SQL injection elsewhere) exposes every merchant's signing secret.
- There is no way to rotate a webhook secret without downtime for the receiver.

## Task

1. Merchant API keys: `POST /api/v1/api-keys` issues a random key (`pk_live_...`) shown once.
   Store a SHA-256 hash with a prefix index for lookup. Authenticate with
   `Authorization: Bearer`. Support revocation and multiple active keys. Keep Basic for admins,
   or move admins to OIDC.
2. Webhook secrets: encrypt at rest with an envelope key from configuration (AES-GCM, key id
   stored alongside), and support key rotation.
3. Secret rotation: allow two active signing secrets during a grace period. Send both signatures
   (`v1=...,v1=...`) the way common providers do.

## Verification

- Security tests: revoked key returns 401; other merchant's key returns 404 for their resources;
  no plaintext secret in the database (assert on the raw column).
- A simple load test showing the per-request CPU drop.
- `ApplicationStartupIT` and all merchant-isolation tests still pass.
