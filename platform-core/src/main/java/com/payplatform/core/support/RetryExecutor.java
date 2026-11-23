package com.payplatform.core.support;

import java.time.Duration;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Small synchronous retry helper for calls to external systems. The sleeper is injectable so
 * tests can run without real waiting.
 */
public final class RetryExecutor {

    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    /** Callback invoked after each failed attempt (1-based) that will be retried. */
    @FunctionalInterface
    public interface RetryListener {
        void onRetry(int attempt, RuntimeException failure);
    }

    private final int maxAttempts;
    private final BackoffPolicy backoff;
    private final Predicate<RuntimeException> retryable;
    private final Sleeper sleeper;

    public RetryExecutor(int maxAttempts, BackoffPolicy backoff, Predicate<RuntimeException> retryable, Sleeper sleeper) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.maxAttempts = maxAttempts;
        this.backoff = backoff;
        this.retryable = retryable;
        this.sleeper = sleeper;
    }

    public <T> T execute(Supplier<T> call, RetryListener listener) {
        int attempt = 1;
        while (true) {
            try {
                return call.get();
            } catch (RuntimeException e) {
                if (!retryable.test(e) || attempt >= maxAttempts) {
                    throw e;
                }
                listener.onRetry(attempt, e);
                try {
                    sleeper.sleep(backoff.delay(attempt));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                attempt++;
            }
        }
    }

    public int maxAttempts() {
        return maxAttempts;
    }
}
