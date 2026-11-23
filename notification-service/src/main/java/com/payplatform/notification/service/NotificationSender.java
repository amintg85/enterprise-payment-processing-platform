package com.payplatform.notification.service;

import com.payplatform.core.events.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Customer notification channel. This project ships only a logging implementation; an email or
 * SMS provider integration would replace it.
 */
@Component
public class NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(NotificationSender.class);

    public void send(String customerId, String template, EventEnvelope event) {
        log.info("Notification '{}' for customer {} (event {})", template, customerId, event.eventId());
    }
}
