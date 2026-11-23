package com.payplatform.notification.consumer;

import com.payplatform.core.events.PlatformTopics;
import com.payplatform.notification.domain.DeadLetterEvent;
import com.payplatform.notification.persistence.DeadLetterEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;

/**
 * Persists dead-lettered records so operators can inspect them through the admin API.
 */
@Component
public class DeadLetterListener {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterListener.class);

    private final DeadLetterEventRepository repository;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public DeadLetterListener(DeadLetterEventRepository repository, MeterRegistry meterRegistry, Clock clock) {
        this.repository = repository;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @KafkaListener(id = "dead-letters",
            topics = {PlatformTopics.PAYMENTS + PlatformTopics.DLT_SUFFIX,
                    PlatformTopics.REFUNDS + PlatformTopics.DLT_SUFFIX,
                    PlatformTopics.ORDERS + PlatformTopics.DLT_SUFFIX},
            groupId = "notification-dlt")
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        String sourceTopic = header(record, KafkaHeaders.DLT_ORIGINAL_TOPIC);
        // The top-level exception is usually Spring's generic listener wrapper; keep the root cause type too.
        String cause = header(record, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN);
        String message = header(record, KafkaHeaders.DLT_EXCEPTION_MESSAGE);
        String error = cause == null ? message : cause + ": " + message;
        log.warn("Dead-lettered record from {} (key={}): {}", sourceTopic, record.key(), error);
        repository.save(new DeadLetterEvent(sourceTopic == null ? record.topic() : sourceTopic, record.partition(),
                record.offset(), record.key(), record.value(), error, clock.instant()));
        meterRegistry.counter("kafka.dead_letters", "topic", record.topic()).increment();
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
