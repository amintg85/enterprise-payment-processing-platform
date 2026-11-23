package com.payplatform.notification.domain;

public enum DeliveryStatus {
    /** Created, never attempted. */
    PENDING,
    /** At least one attempt failed; another is scheduled at next_attempt_at. */
    RETRYING,
    SUCCEEDED,
    /** Gave up after the maximum number of attempts, or the endpoint was disabled. */
    DEAD
}
