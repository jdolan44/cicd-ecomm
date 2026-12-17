package com.fantastic.order.messaging;

import com.fantastic.order.exception.MalformedEventException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * Reads events from Kafka in two steps. readEnvelope reads only the envelope,
 * so a consumer can pick the handler by eventType; deserialize then reads the
 * whole event as the handler's event class. Unknown fields are ignored, so
 * producers can add optional fields without breaking this consumer.
 */
@Component
public class EventDeserializer {

    private final JsonMapper json;

    public EventDeserializer(JsonMapper json) {
        this.json = json;
    }

    /**
     * @throws MalformedEventException if the message is not JSON, or has no
     *         eventId, eventType or payload
     */
    EventEnvelope readEnvelope(String message) {
        EventEnvelope envelope;
        try {
            envelope = json.readValue(message, EventEnvelope.class);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new MalformedEventException("Not a valid event envelope", e);
        }
        if (envelope == null || envelope.eventId() == null || envelope.eventType() == null
                || envelope.payload() == null || envelope.payload().isNull()) {
            throw new MalformedEventException("Event envelope needs eventId, eventType and payload");
        }
        return envelope;
    }

    /** @throws MalformedEventException if the event does not fit {@code eventClass} */
    <T extends IntegrationEvent> T deserialize(EventEnvelope envelope, Class<T> eventClass) {
        try {
            return json.convertValue(envelope, eventClass);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new MalformedEventException(
                    "Payload of " + envelope.eventType() + " " + envelope.eventId() + " is not valid", e);
        }
    }

    /** The envelope every event shares; the payload stays a tree until the handler knows its type. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EventEnvelope(UUID eventId, String eventType, Integer eventVersion, JsonNode payload) {
    }
}
