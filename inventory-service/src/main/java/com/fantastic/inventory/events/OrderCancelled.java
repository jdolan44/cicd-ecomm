package com.fantastic.inventory.events;

import java.time.Instant;
import java.util.UUID;

public record OrderCancelled(UUID eventId, int eventVersion, Instant occurredAt, Payload payload)
        implements IntegrationEvent {

    public static final String TYPE = "OrderCancelled";

    @Override
    public String eventType() {
        return TYPE;
    }

    public record Payload(UUID orderId) {
    }
}
