package com.fantastic.order.messaging;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * contracts/events/OrderPlaced.json, version 1, published on order-events.
 * Money is an integer number of cents.
 */
public record OrderPlaced(UUID eventId, int eventVersion, Instant occurredAt, Payload payload)
        implements IntegrationEvent {

    public static final String TYPE = "OrderPlaced";
    public static final int VERSION = 1;

    @Override
    public String eventType() {
        return TYPE;
    }

    public record Payload(UUID orderId, long userId, List<Item> items, long totalCents) {
    }

    public record Item(long productId, int quantity, long unitPriceCents) {
    }
}
