package com.fantastic.order.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * contracts/events/InventoryReservationFailed.json, consumed from inventory-events:
 * rejects a PENDING order. Only the fields order-service reads; unknown fields are
 * ignored, so inventory-service can add optional ones without breaking this
 * consumer.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record InventoryReservationFailed(UUID eventId, Integer eventVersion, Payload payload)
        implements IntegrationEvent {

    public static final String TYPE = "InventoryReservationFailed";

    @Override
    public String eventType() {
        return TYPE;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(UUID orderId, String reason) {
        public Payload {
            if (orderId == null) {
                throw new IllegalArgumentException(TYPE + " has no orderId");
            }
        }
    }
}
