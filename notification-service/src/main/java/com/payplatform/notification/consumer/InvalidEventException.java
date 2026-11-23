package com.payplatform.notification.consumer;

/**
 * The record can never be processed (malformed JSON, missing required fields). Not retried;
 * routed straight to the dead-letter topic.
 */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message) {
        super(message);
    }

    public InvalidEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
