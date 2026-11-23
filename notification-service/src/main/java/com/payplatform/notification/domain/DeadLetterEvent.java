package com.payplatform.notification.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A Kafka record that could not be processed and was routed to a dead-letter topic.
 */
@Entity
@Table(name = "dead_letter_events")
public class DeadLetterEvent extends AssignedIdEntity {

    @Id
    private UUID id;

    @Column(name = "source_topic", nullable = false)
    private String sourceTopic;

    @Column(name = "partition_no")
    private Integer partition;

    @Column(name = "offset_no")
    private Long offset;

    @Column(name = "message_key")
    private String messageKey;

    private String payload;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected DeadLetterEvent() {
    }

    public DeadLetterEvent(String sourceTopic, Integer partition, Long offset, String messageKey, String payload,
                           String errorMessage, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.sourceTopic = sourceTopic;
        this.partition = partition;
        this.offset = offset;
        this.messageKey = messageKey;
        this.payload = payload;
        this.errorMessage = errorMessage == null ? null : errorMessage.substring(0, Math.min(2000, errorMessage.length()));
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public String getSourceTopic() {
        return sourceTopic;
    }

    public Integer getPartition() {
        return partition;
    }

    public Long getOffset() {
        return offset;
    }

    public String getMessageKey() {
        return messageKey;
    }

    public String getPayload() {
        return payload;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
