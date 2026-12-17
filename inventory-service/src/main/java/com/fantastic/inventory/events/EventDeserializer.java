package com.fantastic.inventory.events;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;

@Component
public class EventDeserializer {

    private final ObjectMapper json;

    public EventDeserializer(ObjectMapper json) {
        this.json = json.rebuild()
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT, DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                        DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                        DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .build();
    }

    EventEnvelope readEnvelope(String message) {
        JsonNode envelope;
        try {
            envelope = json.readTree(message);
        } catch (JacksonException exception) {
            throw new InvalidOrderEventException("Invalid order event JSON", exception);
        }
        if (envelope == null || !envelope.isObject()) {
            throw new InvalidOrderEventException("Expected an order event object");
        }
        JsonNode type = envelope.path("eventType");
        if (!type.isString() || type.asString().isBlank()) {
            throw new InvalidOrderEventException("Expected a non-empty eventType");
        }
        return new EventEnvelope(type.asString(), envelope);
    }

    <T extends IntegrationEvent> T deserialize(EventEnvelope envelope, Class<T> eventClass) {
        JsonNode version = envelope.body().path("eventVersion");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.asInt() != 1) {
            throw new InvalidOrderEventException("Unsupported order event version");
        }
        if (!envelope.body().path("occurredAt").isString()) {
            throw new InvalidOrderEventException("Expected occurredAt as an ISO-8601 string");
        }

        try {
            return json.treeToValue(envelope.body(), eventClass);
        } catch (JacksonException exception) {
            throw new InvalidOrderEventException("Invalid " + envelope.eventType() + " event", exception);
        }
    }

    record EventEnvelope(String eventType, JsonNode body) {
    }

    static class InvalidOrderEventException extends RuntimeException {
        InvalidOrderEventException(String message) {
            super(message);
        }

        InvalidOrderEventException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
