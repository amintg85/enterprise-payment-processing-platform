package com.payplatform.notification.config;

import com.payplatform.core.events.PlatformTopics;
import com.payplatform.notification.consumer.InvalidEventException;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

import java.time.Duration;

/**
 * Consumer error handling: transient failures are retried in-place with exponential backoff;
 * records that still fail, or that are invalid, are published to {@code <topic>.DLT}.
 * Spring Boot applies this {@link DefaultErrorHandler} bean to the default listener container factory.
 */
@Configuration
@EnableConfigurationProperties(WebhookProperties.class)
public class KafkaConsumerConfig {

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template,
                                                 @Value("${platform.kafka.consumer-retry.initial-interval:PT0.5S}") Duration initial,
                                                 @Value("${platform.kafka.consumer-retry.max-elapsed:PT5S}") Duration maxElapsed) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(PlatformTopics.deadLetterTopic(record.topic()), -1));
        ExponentialBackOff backOff = new ExponentialBackOff(initial.toMillis(), 2.0);
        backOff.setMaxElapsedTime(maxElapsed.toMillis());
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidEventException.class);
        return handler;
    }
}
