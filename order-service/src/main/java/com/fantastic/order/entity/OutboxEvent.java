package com.fantastic.order.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * An event waiting to be published to Kafka. It is written in the same
 * transaction as the order change it describes, and a relay publishes it later.
 * Not used yet: the table exists so the schema is ready.
 */
@Entity
@Table(name = "outbox")
public class OutboxEvent {

    /** The eventId consumers record to recognise duplicates. */
    @Id
    private UUID eventId;

    @Column(nullable = false)
    private String topic;

    /** Kafka message key: the order ID. */
    @Column(nullable = false)
    private String eventKey;

    @Column(nullable = false)
    private String eventType;

    /** The event as JSON. */
    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /** Null until the relay has published the event. */
    private Instant publishedAt;

    protected OutboxEvent() {
        // for JPA
    }

    public OutboxEvent(String topic, String eventKey, String eventType, String payload) {
        this.eventId = UUID.randomUUID();
        this.topic = topic;
        this.eventKey = eventKey;
        this.eventType = eventType;
        this.payload = payload;
        this.createdAt = Instant.now();
    }

    public void markPublished() {
        this.publishedAt = Instant.now();
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getTopic() {
        return topic;
    }

    public String getEventKey() {
        return eventKey;
    }

    public String getEventType() {
        return eventType;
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
