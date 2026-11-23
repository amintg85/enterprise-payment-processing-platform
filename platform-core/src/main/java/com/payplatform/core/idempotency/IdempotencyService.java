package com.payplatform.core.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.support.Hashing;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;

/**
 * Implements idempotent request handling backed by the {@code idempotency_records} table.
 *
 * <p>Protocol:
 * <ol>
 *   <li>Acquire the key in its own short transaction ({@code INSERT ... ON CONFLICT DO NOTHING}).</li>
 *   <li>Run the business action (which manages its own transactions).</li>
 *   <li>Store the serialized response, or release the key if the action threw.</li>
 * </ol>
 * A retried request with the same key and payload replays the stored response. The same key
 * with a different payload is rejected with 422. A request arriving while the first is still
 * running receives 409. A lease ({@code locked_until}) lets a key be taken over if the original
 * request crashed without releasing it.
 */
@Service
public class IdempotencyService {

    public static final String REPLAY_HEADER = "Idempotent-Replayed";
    private static final int MAX_KEY_LENGTH = 255;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate requiresNew;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Duration lease;

    public IdempotencyService(JdbcTemplate jdbc,
                              PlatformTransactionManager txManager,
                              ObjectMapper objectMapper,
                              Clock clock,
                              @Value("${platform.idempotency.lease:PT30S}") Duration lease) {
        this.jdbc = jdbc;
        this.requiresNew = new TransactionTemplate(txManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.lease = lease;
    }

    public <T> ResponseEntity<T> execute(String scope,
                                         String key,
                                         Object request,
                                         Class<T> responseType,
                                         Supplier<ResponseEntity<T>> action) {
        validateKey(key);
        String requestHash = Hashing.sha256Hex(toJson(request));
        Acquisition acquisition = requiresNew.execute(status -> acquire(scope, key, requestHash));
        if (acquisition instanceof Acquisition.Replay replay) {
            T body = fromJson(replay.body(), responseType);
            return ResponseEntity.status(replay.status()).header(REPLAY_HEADER, "true").body(body);
        }

        ResponseEntity<T> response;
        try {
            response = action.get();
        } catch (RuntimeException e) {
            requiresNew.executeWithoutResult(status -> release(scope, key));
            throw e;
        }
        String body = toJson(response.getBody());
        requiresNew.executeWithoutResult(status -> complete(scope, key, response.getStatusCode().value(), body));
        return response;
    }

    private Acquisition acquire(String scope, String key, String requestHash) {
        Instant now = clock.instant();
        int inserted = jdbc.update("""
                INSERT INTO idempotency_records (scope, idempotency_key, request_hash, status, locked_until, created_at)
                VALUES (?, ?, ?, 'IN_PROGRESS', ?, ?)
                ON CONFLICT (scope, idempotency_key) DO NOTHING
                """, scope, key, requestHash, Timestamp.from(now.plus(lease)), Timestamp.from(now));
        if (inserted == 1) {
            return new Acquisition.Acquired();
        }

        List<Record> existing = jdbc.query("""
                SELECT request_hash, status, response_status, response_body, locked_until
                FROM idempotency_records WHERE scope = ? AND idempotency_key = ? FOR UPDATE
                """, (rs, i) -> new Record(rs.getString(1), rs.getString(2), (Integer) rs.getObject(3),
                rs.getString(4), rs.getTimestamp(5).toInstant()), scope, key);
        if (existing.isEmpty()) {
            // Row was released between our insert attempt and the read; let the client retry.
            throw inProgress();
        }
        Record record = existing.get(0);
        if (!record.requestHash().equals(requestHash)) {
            throw PlatformException.businessRule("IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used with a different request payload");
        }
        if ("COMPLETED".equals(record.status())) {
            return new Acquisition.Replay(record.responseStatus(), record.responseBody());
        }
        if (record.lockedUntil().isAfter(now)) {
            throw inProgress();
        }
        // Lease expired: the original request most likely crashed. Take over the key.
        jdbc.update("UPDATE idempotency_records SET locked_until = ? WHERE scope = ? AND idempotency_key = ?",
                Timestamp.from(now.plus(lease)), scope, key);
        return new Acquisition.Acquired();
    }

    private void complete(String scope, String key, int status, String body) {
        jdbc.update("""
                UPDATE idempotency_records
                SET status = 'COMPLETED', response_status = ?, response_body = ?, completed_at = ?
                WHERE scope = ? AND idempotency_key = ?
                """, status, body, Timestamp.from(clock.instant()), scope, key);
    }

    private void release(String scope, String key) {
        jdbc.update("DELETE FROM idempotency_records WHERE scope = ? AND idempotency_key = ? AND status = 'IN_PROGRESS'",
                scope, key);
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw PlatformException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required");
        }
        if (key.length() > MAX_KEY_LENGTH) {
            throw PlatformException.badRequest("IDEMPOTENCY_KEY_INVALID", "Idempotency-Key must be at most 255 characters");
        }
    }

    private static PlatformException inProgress() {
        return new PlatformException(HttpStatus.CONFLICT, "IDEMPOTENCY_REQUEST_IN_PROGRESS",
                "A request with this Idempotency-Key is still being processed");
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to serialize idempotent payload", e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        try {
            return json == null ? null : objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to deserialize stored idempotent response", e);
        }
    }

    private record Record(String requestHash, String status, Integer responseStatus, String responseBody,
                          Instant lockedUntil) {
    }

    private sealed interface Acquisition {
        record Acquired() implements Acquisition {
        }

        record Replay(int status, String body) implements Acquisition {
        }
    }
}
