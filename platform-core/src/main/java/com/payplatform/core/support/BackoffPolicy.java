package com.payplatform.core.support;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Exponential backoff with an upper bound and optional proportional jitter.
 *
 * @param initial    delay before the first retry
 * @param multiplier growth factor applied per attempt
 * @param max        upper bound for any single delay
 * @param jitter     fraction (0..1) of the computed delay that is randomized
 */
public record BackoffPolicy(Duration initial, double multiplier, Duration max, double jitter) {

    public BackoffPolicy {
        if (initial.isNegative() || max.isNegative()) {
            throw new IllegalArgumentException("durations must be >= 0");
        }
        if (multiplier < 1.0) {
            throw new IllegalArgumentException("multiplier must be >= 1");
        }
        if (jitter < 0 || jitter > 1) {
            throw new IllegalArgumentException("jitter must be within [0, 1]");
        }
    }

    /**
     * Delay to wait after the given failed attempt (1-based) before trying again, without jitter.
     */
    public Duration baseDelay(int attempt) {
        if (attempt < 1) {
            throw new IllegalArgumentException("attempt must be >= 1");
        }
        double millis = initial.toMillis() * Math.pow(multiplier, attempt - 1);
        long capped = (long) Math.min(millis, (double) max.toMillis());
        return Duration.ofMillis(capped);
    }

    /**
     * Delay including jitter; the result is always within {@code [base * (1 - jitter), base]}.
     */
    public Duration delay(int attempt) {
        long base = baseDelay(attempt).toMillis();
        if (jitter == 0 || base == 0) {
            return Duration.ofMillis(base);
        }
        long spread = (long) (base * jitter);
        long reduction = ThreadLocalRandom.current().nextLong(spread + 1);
        return Duration.ofMillis(base - reduction);
    }
}
