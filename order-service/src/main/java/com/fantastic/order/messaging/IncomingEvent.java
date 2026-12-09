package com.fantastic.order.messaging;

import com.fantastic.order.exception.MalformedEventException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/**
 * An event read from Kafka. Only the envelope is read here; the payload stays
 * a tree until the handler knows its type. Unknown fields are ignored, so
 * producers can add optional fields without breaking this consumer.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record IncomingEvent(UUID eventId, String eventType, Integer eventVersion, JsonNode payload) {

    /**
     * @throws MalformedEventException if the message is not JSON, or has no
     *         eventId, eventType or payload
     */
    public static IncomingEvent parse(JsonMapper json, String message) {
        IncomingEvent event;
        try {
            event = json.readValue(message, IncomingEvent.class);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new MalformedEventException("Not a valid event envelope", e);
        }
        if (event == null || event.eventId() == null || event.eventType() == null
                || event.payload() == null || event.payload().isNull()) {
            throw new MalformedEventException("Event envelope needs eventId, eventType and payload");
        }
        return event;
    }

    /** @throws MalformedEventException if the payload does not fit {@code type} */
    public <T> T payloadAs(JsonMapper json, Class<T> type) {
        try {
            return json.treeToValue(payload, type);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new MalformedEventException("Payload of " + eventType + " " + eventId + " is not valid", e);
        }
    }
}
