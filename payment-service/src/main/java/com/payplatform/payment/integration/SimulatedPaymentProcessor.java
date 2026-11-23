package com.payplatform.payment.integration;

import com.payplatform.payment.config.PaymentProperties;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-process stand-in for a card processor with deterministic behaviour driven by test tokens.
 * There is no real network integration in this project; this class is the seam where one would go.
 *
 * <table>
 *   <tr><th>token</th><th>behaviour</th></tr>
 *   <tr><td>tok_decline</td><td>authorization declined ({@code card_declined})</td></tr>
 *   <tr><td>tok_insufficient</td><td>authorization declined ({@code insufficient_funds})</td></tr>
 *   <tr><td>tok_unavailable</td><td>every call fails transiently</td></tr>
 *   <tr><td>tok_flaky</td><td>first two calls per reference fail transiently, then succeed</td></tr>
 *   <tr><td>tok_capture_fail</td><td>authorization succeeds, capture is declined</td></tr>
 *   <tr><td>tok_refund_fail</td><td>refunds are declined</td></tr>
 *   <tr><td>tok_slow</td><td>every call takes {@code platform.payments.simulator.slow-latency}</td></tr>
 *   <tr><td>anything else</td><td>approved</td></tr>
 * </table>
 */
@Component
public class SimulatedPaymentProcessor implements PaymentProcessorGateway {

    private static final int FLAKY_FAILURES = 2;

    private final Map<String, Integer> flakyCalls = new ConcurrentHashMap<>();
    private final PaymentProperties properties;

    public SimulatedPaymentProcessor(PaymentProperties properties) {
        this.properties = properties;
    }

    @Override
    public ProcessorResponse authorize(String reference, String token, long amountMinor, String currency) {
        simulateTransport(reference, token);
        return switch (token) {
            case "tok_decline" -> ProcessorResponse.declined("card_declined", "The card was declined");
            case "tok_insufficient" -> ProcessorResponse.declined("insufficient_funds", "Insufficient funds on card");
            default -> ProcessorResponse.approved("auth_" + UUID.randomUUID());
        };
    }

    @Override
    public ProcessorResponse capture(String reference, String processorReference, String token, long amountMinor,
                                     String currency) {
        simulateTransport(reference, token);
        if ("tok_capture_fail".equals(token)) {
            return ProcessorResponse.declined("capture_declined", "Capture rejected by issuer");
        }
        return ProcessorResponse.approved(processorReference);
    }

    @Override
    public ProcessorResponse voidAuthorization(String reference, String processorReference, String token) {
        simulateTransport(reference, token);
        return ProcessorResponse.approved(processorReference);
    }

    @Override
    public ProcessorResponse refund(String reference, String processorReference, String token, long amountMinor,
                                    String currency) {
        simulateTransport(reference, token);
        if ("tok_refund_fail".equals(token)) {
            return ProcessorResponse.declined("refund_declined", "Refund rejected by processor");
        }
        return ProcessorResponse.approved("re_" + UUID.randomUUID());
    }

    private void simulateTransport(String reference, String token) {
        if (token == null) {
            return;
        }
        switch (token) {
            case "tok_unavailable" -> throw new ProcessorUnavailableException("Processor timed out");
            case "tok_flaky" -> {
                int calls = flakyCalls.merge(reference, 1, Integer::sum);
                if (calls <= FLAKY_FAILURES) {
                    throw new ProcessorUnavailableException("Processor returned 503 (call " + calls + ")");
                }
                flakyCalls.remove(reference);
            }
            case "tok_slow" -> sleep(properties.getSimulator().getSlowLatency().toMillis());
            default -> {
            }
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProcessorUnavailableException("Interrupted");
        }
    }
}
