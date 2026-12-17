package com.fantastic.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent
{
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID id;

    @Column(nullable = false, length = 249)
    private String topic;

    @Column(name = "message_key", nullable = false, length = 255)
    private String messageKey;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant publishedAt;

    protected OutboxEvent() { }

    public OutboxEvent(UUID id, String topic, String messageKey, String payload)
    {
        this.id = id;
        this.topic = topic;
        this.messageKey = messageKey;
        this.payload = payload;
    }

    @PrePersist
    protected void onCreate()
    {
        if (createdAt == null)
        {
            createdAt = Instant.now();
        }
    }

    public void markPublished(Instant publishedAt)
    {
        this.publishedAt = publishedAt;
    }

    public UUID getId()
    {
        return id;
    }

    public String getTopic()
    {
        return topic;
    }

    public String getMessageKey()
    {
        return messageKey;
    }

    public String getPayload()
    {
        return payload;
    }

    public Instant getCreatedAt()
    {
        return createdAt;
    }

    public Instant getPublishedAt()
    {
        return publishedAt;
    }

}
