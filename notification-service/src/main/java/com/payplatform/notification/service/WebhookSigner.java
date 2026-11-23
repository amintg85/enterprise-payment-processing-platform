package com.payplatform.notification.service;

import com.payplatform.core.support.Hashing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Signs webhook payloads. Receivers verify with:
 * {@code HMAC_SHA256(secret, timestamp + "." + body) == v1} and should reject stale timestamps
 * to limit replay.
 */
public final class WebhookSigner {

    public static final String SIGNATURE_HEADER = "X-Webhook-Signature";
    public static final String TIMESTAMP_HEADER = "X-Webhook-Timestamp";
    public static final String EVENT_ID_HEADER = "X-Webhook-Event-Id";
    public static final String DELIVERY_ID_HEADER = "X-Webhook-Delivery-Id";

    private WebhookSigner() {
    }

    public static String sign(String secret, long timestampSeconds, String body) {
        return "v1=" + Hashing.hmacSha256Hex(secret, timestampSeconds + "." + body);
    }

    public static boolean verify(String secret, long timestampSeconds, String body, String signatureHeader) {
        String expected = sign(secret, timestampSeconds, body);
        return signatureHeader != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), signatureHeader.getBytes(StandardCharsets.UTF_8));
    }
}
