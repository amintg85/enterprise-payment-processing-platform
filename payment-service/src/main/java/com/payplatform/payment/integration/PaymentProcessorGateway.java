package com.payplatform.payment.integration;

/**
 * Port to the external card processor. Implementations must treat {@code reference} as an
 * idempotency key: repeating a call with the same reference must not create a second charge.
 * That property is what makes it safe for the platform to retry transient failures.
 *
 * <p>Transient failures (timeouts, 5xx) are signalled with {@link ProcessorUnavailableException};
 * business declines are returned as a non-approved {@link ProcessorResponse}.
 */
public interface PaymentProcessorGateway {

    ProcessorResponse authorize(String reference, String paymentToken, long amountMinor, String currency);

    ProcessorResponse capture(String reference, String processorReference, String paymentToken, long amountMinor,
                              String currency);

    ProcessorResponse voidAuthorization(String reference, String processorReference, String paymentToken);

    ProcessorResponse refund(String reference, String processorReference, String paymentToken, long amountMinor,
                             String currency);
}
