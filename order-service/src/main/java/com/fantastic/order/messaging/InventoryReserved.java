package com.fantastic.order.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * contracts/events/InventoryReserved.json, consumed from inventory-events:
 * confirms a PENDING order. Only the fields order-service reads; unknown fields are
 * ignored, so inventory-service can add optional ones without breaking this
 * consumer.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record InventoryReserved(UUID eventId, Integer eventVersion, Payload payload)
        implements IntegrationEvent {

    public static final String TYPE = "InventoryReserved";

    @Override
    public String eventType() {
        return TYPE;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(UUID orderId) {
        public Payload {
            if (orderId == null) {
                throw new IllegalArgumentException(TYPE + " has no orderId");
            }
        }
    }
}
