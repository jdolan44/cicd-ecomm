package com.fantastic.order.entity;

import jakarta.persistence.*;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * An order event waiting to be published to Kafka: a row of the outbox table.
 * It is written in the same transaction as the order change it describes, and
 * OrderEventRelay publishes it later, so an order is never saved without its
 * event or the other way round.
 */
@Entity
@Table(name = "outbox")
public class OrderEvent implements Persistable<UUID> {

    /** The eventId consumers record to recognise duplicates; the same value is in the payload. */
    @Id
    private UUID eventId;

    @Column(nullable = false)
    private String topic;

    /** Kafka message key: the order ID. */
    @Column(nullable = false)
    private String messageKey;

    /**
     * The whole event envelope as JSON, exactly as it is sent: eventId,
     * eventType, eventVersion, occurredAt and payload. The event type is read
     * from here; there is no separate column for it.
     */
    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /** Null until the relay has published the event. */
    private Instant publishedAt;

    /** The ID is assigned here, so tell Spring Data to insert rather than merge. */
    @Transient
    private boolean isNew = true;

    protected OrderEvent() {
        // for JPA
    }

    public OrderEvent(String topic, String messageKey, String payload) {
        this(UUID.randomUUID(), topic, messageKey, payload);
    }

    public OrderEvent(UUID eventId, String topic, String messageKey, String payload) {
        this.eventId = eventId;
        this.topic = topic;
        this.messageKey = messageKey;
        this.payload = payload;
        this.createdAt = Instant.now();
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    public void markPublished() {
        this.publishedAt = Instant.now();
    }

    @Override
    public UUID getId() {
        return eventId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getTopic() {
        return topic;
    }

    public String getMessageKey() {
        return messageKey;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
