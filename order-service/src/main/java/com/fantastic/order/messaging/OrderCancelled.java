package com.fantastic.order.messaging;

import java.time.Instant;
import java.util.UUID;

/** contracts/events/OrderCancelled.json, version 1, published on order-events. */
public record OrderCancelled(UUID eventId, int eventVersion, Instant occurredAt, Payload payload)
        implements IntegrationEvent {

    public static final String TYPE = "OrderCancelled";
    public static final int VERSION = 1;

    @Override
    public String eventType() {
        return TYPE;
    }

    public record Payload(UUID orderId) {
    }
}
