package com.fantastic.order.entity;

import jakarta.persistence.*;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * The eventId of an inventory or user event this service has already handled.
 * It is saved in the same transaction as the change the event caused, so a
 * redelivered event is recognised and skipped; the primary key also stops two
 * deliveries of one event that race each other.
 */
@Entity
@Table(name = "processed_events")
public class ProcessedEvent implements Persistable<UUID> {

    @Id
    private UUID eventId;

    /** The event type, kept to make the table readable when debugging. */
    @Column(length = 64)
    private String eventType;

    @Column(nullable = false, updatable = false)
    private Instant processedAt;

    /** The ID is assigned here, so tell Spring Data to insert rather than merge. */
    @Transient
    private boolean isNew = true;

    protected ProcessedEvent() {
        // for JPA
    }

    public ProcessedEvent(UUID eventId) {
        this(eventId, null);
    }

    public ProcessedEvent(UUID eventId, String eventType) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.processedAt = Instant.now();
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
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

    public String getEventType() {
        return eventType;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
