package com.payplatform.notification.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payplatform.core.events.EventEnvelope;
import com.payplatform.core.events.EventTypes;
import com.payplatform.notification.consumer.InvalidEventException;
import com.payplatform.notification.domain.Notification;
import com.payplatform.notification.domain.WebhookDelivery;
import com.payplatform.notification.domain.WebhookEndpoint;
import com.payplatform.notification.persistence.NotificationRepository;
import com.payplatform.notification.persistence.ProcessedEventStore;
import com.payplatform.notification.persistence.WebhookDeliveryRepository;
import com.payplatform.notification.persistence.WebhookEndpointRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * Fans an incoming platform event out to webhook deliveries and customer notifications.
 * The de-duplication marker and all side effects commit atomically, so a redelivered event
 * (outbox retry, consumer rebalance) produces no duplicate deliveries.
 */
@Service
public class EventRoutingService {

    public static final String CONSUMER_NAME = "notification-service";

    private static final Logger log = LoggerFactory.getLogger(EventRoutingService.class);

    private static final Map<String, String> CUSTOMER_TEMPLATES = Map.of(
            EventTypes.PAYMENT_CAPTURED, "payment_receipt",
            EventTypes.REFUND_SUCCEEDED, "refund_confirmation",
            EventTypes.ORDER_PAID, "order_confirmation");

    private final ObjectMapper objectMapper;
    private final ProcessedEventStore processedEvents;
    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final NotificationRepository notifications;
    private final NotificationSender notificationSender;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public EventRoutingService(ObjectMapper objectMapper, ProcessedEventStore processedEvents,
                               WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries,
                               NotificationRepository notifications, NotificationSender notificationSender,
                               MeterRegistry meterRegistry, Clock clock) {
        this.objectMapper = objectMapper;
        this.processedEvents = processedEvents;
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.notifications = notifications;
        this.notificationSender = notificationSender;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Transactional
    public void route(String rawEvent) {
        EventEnvelope event = parse(rawEvent);
        Instant now = clock.instant();
        if (!processedEvents.markProcessed(CONSUMER_NAME, event.eventId(), now)) {
            log.debug("Skipping duplicate event {}", event.eventId());
            meterRegistry.counter("events.duplicates", "type", event.eventType()).increment();
            return;
        }

        int created = 0;
        for (WebhookEndpoint endpoint : endpoints.findByMerchantIdAndActiveTrue(event.merchantId())) {
            if (endpoint.subscribesTo(event.eventType())) {
                deliveries.save(new WebhookDelivery(endpoint.getId(), event.merchantId(), event.eventId(),
                        event.eventType(), rawEvent, now));
                created++;
            }
        }

        String template = CUSTOMER_TEMPLATES.get(event.eventType());
        if (template != null) {
            Object customerId = event.data() == null ? null : event.data().get("customerId");
            String customer = customerId == null ? null : customerId.toString();
            notificationSender.send(customer, template, event);
            notifications.save(new Notification(event.eventId(), event.merchantId(), customer, "EMAIL", template,
                    "SENT", now));
        }
        meterRegistry.counter("events.routed", "type", event.eventType()).increment();
        log.debug("Routed event {} ({}) to {} webhook endpoint(s)", event.eventId(), event.eventType(), created);
    }

    private EventEnvelope parse(String rawEvent) {
        if (rawEvent == null || rawEvent.isBlank()) {
            throw new InvalidEventException("Empty event payload");
        }
        EventEnvelope event;
        try {
            event = objectMapper.readValue(rawEvent, EventEnvelope.class);
        } catch (JsonProcessingException e) {
            throw new InvalidEventException("Malformed event payload: " + e.getOriginalMessage(), e);
        }
        if (event.eventId() == null || event.eventType() == null || event.merchantId() == null) {
            throw new InvalidEventException("Event is missing eventId, eventType or merchantId");
        }
        return event;
    }
}
