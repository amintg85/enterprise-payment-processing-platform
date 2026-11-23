package com.payplatform.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Set;

@ConfigurationProperties(prefix = "platform.payments")
public class PaymentProperties {

    /** ISO-4217 codes accepted for payments and orders. */
    private Set<String> supportedCurrencies = Set.of("USD", "EUR", "GBP");

    /** Largest single payment amount in minor units. */
    private long maxAmountMinor = 100_000_000L;

    private final Retry retry = new Retry();

    private final Simulator simulator = new Simulator();

    public Set<String> getSupportedCurrencies() {
        return supportedCurrencies;
    }

    public void setSupportedCurrencies(Set<String> supportedCurrencies) {
        this.supportedCurrencies = supportedCurrencies;
    }

    public long getMaxAmountMinor() {
        return maxAmountMinor;
    }

    public void setMaxAmountMinor(long maxAmountMinor) {
        this.maxAmountMinor = maxAmountMinor;
    }

    public Retry getRetry() {
        return retry;
    }

    public Simulator getSimulator() {
        return simulator;
    }

    public static class Retry {
        private int maxAttempts = 3;
        private Duration initialBackoff = Duration.ofMillis(200);
        private double multiplier = 2.0;
        private Duration maxBackoff = Duration.ofSeconds(2);

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public Duration getInitialBackoff() {
            return initialBackoff;
        }

        public void setInitialBackoff(Duration initialBackoff) {
            this.initialBackoff = initialBackoff;
        }

        public double getMultiplier() {
            return multiplier;
        }

        public void setMultiplier(double multiplier) {
            this.multiplier = multiplier;
        }

        public Duration getMaxBackoff() {
            return maxBackoff;
        }

        public void setMaxBackoff(Duration maxBackoff) {
            this.maxBackoff = maxBackoff;
        }
    }

    public static class Simulator {
        private Duration slowLatency = Duration.ofSeconds(2);

        public Duration getSlowLatency() {
            return slowLatency;
        }

        public void setSlowLatency(Duration slowLatency) {
            this.slowLatency = slowLatency;
        }
    }
}
