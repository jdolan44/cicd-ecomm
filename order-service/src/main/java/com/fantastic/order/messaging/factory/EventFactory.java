package com.fantastic.order.messaging.factory;

import com.fantastic.order.entity.OutboxEvent;
import com.fantastic.order.messaging.EventEnvelope;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

/**
 * Wraps an event payload in the envelope every event shares (contracts/events)
 * and turns it into an outbox row. Knows nothing about orders: the
 * event-specific factories (OrderEventFactory) decide what goes in the payload.
 */
@Component
public class EventFactory {

    private final JsonMapper json;

    public EventFactory(JsonMapper json) {
        this.json = json;
    }

    /**
     * @param topic        the Kafka topic the relay will publish to
     * @param messageKey   the Kafka message key (the ID of the entity the event is about)
     * @param eventType    e.g. OrderPlaced
     * @param eventVersion the payload's version; a breaking change gets a new one
     * @param payload      the event-specific data, serialised to JSON as it is
     */
    public OutboxEvent create(String topic, String messageKey, String eventType, int eventVersion, Object payload) {
        UUID eventId = UUID.randomUUID();
        String envelope = json.writeValueAsString(
                new EventEnvelope<>(eventId, eventType, eventVersion, Instant.now().toString(), payload));
        return new OutboxEvent(eventId, topic, messageKey, envelope);
    }
}
