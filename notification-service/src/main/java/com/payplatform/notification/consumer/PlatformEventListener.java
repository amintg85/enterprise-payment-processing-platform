package com.payplatform.notification.consumer;

import com.payplatform.core.events.PlatformTopics;
import com.payplatform.notification.service.EventRoutingService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class PlatformEventListener {

    private final EventRoutingService routing;

    public PlatformEventListener(EventRoutingService routing) {
        this.routing = routing;
    }

    @KafkaListener(id = "platform-events",
            topics = {PlatformTopics.PAYMENTS, PlatformTopics.REFUNDS, PlatformTopics.ORDERS},
            groupId = "notification-service",
            concurrency = "${platform.kafka.listener-concurrency:1}")
    public void onEvent(ConsumerRecord<String, String> record) {
        routing.route(record.value());
    }
}
