package com.fantastic.order.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * contracts/events/UserDeactivated.json, consumed from user-events. Only the
 * fields order-service reads; unknown fields are ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserDeactivated(UUID eventId, Integer eventVersion, Payload payload)
        implements IntegrationEvent {

    public static final String TYPE = "UserDeactivated";

    @Override
    public String eventType() {
        return TYPE;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(Long userId) {
        public Payload {
            if (userId == null) {
                throw new IllegalArgumentException(TYPE + " has no userId");
            }
        }
    }
}
