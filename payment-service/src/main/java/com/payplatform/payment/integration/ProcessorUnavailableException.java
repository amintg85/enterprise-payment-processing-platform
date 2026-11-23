package com.payplatform.payment.integration;

import com.payplatform.core.error.PlatformException;
import org.springframework.http.HttpStatus;

/**
 * Transient processor failure (network error, timeout, 5xx). Safe to retry. If it escapes the
 * retry policy it is reported to API clients as 503 PROCESSOR_UNAVAILABLE.
 */
public class ProcessorUnavailableException extends PlatformException {

    public ProcessorUnavailableException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "PROCESSOR_UNAVAILABLE", message);
    }
}
