package com.payplatform.core.support;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetryAndBackoffTest {

    static class Transient extends RuntimeException {
    }

    private final List<Duration> sleeps = new ArrayList<>();
    private final BackoffPolicy backoff = new BackoffPolicy(Duration.ofMillis(100), 2.0, Duration.ofMillis(350), 0);

    private RetryExecutor executor(int maxAttempts) {
        return new RetryExecutor(maxAttempts, backoff, e -> e instanceof Transient, sleeps::add);
    }

    @Test
    void backoffGrowsExponentiallyAndIsCapped() {
        assertThat(backoff.baseDelay(1)).isEqualTo(Duration.ofMillis(100));
        assertThat(backoff.baseDelay(2)).isEqualTo(Duration.ofMillis(200));
        assertThat(backoff.baseDelay(3)).isEqualTo(Duration.ofMillis(350));
        assertThat(backoff.baseDelay(30)).isEqualTo(Duration.ofMillis(350));
    }

    @Test
    void jitterStaysWithinBounds() {
        BackoffPolicy jittered = new BackoffPolicy(Duration.ofMillis(1000), 2.0, Duration.ofSeconds(60), 0.25);
        for (int i = 0; i < 500; i++) {
            assertThat(jittered.delay(1).toMillis()).isBetween(750L, 1000L);
        }
    }

    @Test
    void retriesTransientFailuresUntilSuccess() {
        AtomicInteger calls = new AtomicInteger();
        List<Integer> retried = new ArrayList<>();
        String result = executor(3).execute(() -> {
            if (calls.incrementAndGet() < 3) {
                throw new Transient();
            }
            return "ok";
        }, (attempt, e) -> retried.add(attempt));
        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(3);
        assertThat(retried).containsExactly(1, 2);
        assertThat(sleeps).containsExactly(Duration.ofMillis(100), Duration.ofMillis(200));
    }

    @Test
    void givesUpAfterMaxAttemptsAndRethrowsLastFailure() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> executor(3).execute(() -> {
            calls.incrementAndGet();
            throw new Transient();
        }, (a, e) -> { })).isInstanceOf(Transient.class);
        assertThat(calls).hasValue(3);
        assertThat(sleeps).hasSize(2);
    }

    @Test
    void doesNotRetryNonRetryableFailures() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> executor(5).execute(() -> {
            calls.incrementAndGet();
            throw new IllegalStateException("business error");
        }, (a, e) -> { })).isInstanceOf(IllegalStateException.class);
        assertThat(calls).hasValue(1);
        assertThat(sleeps).isEmpty();
    }
}
