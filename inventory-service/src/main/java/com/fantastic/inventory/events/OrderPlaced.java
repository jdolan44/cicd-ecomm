package com.fantastic.inventory.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderPlaced(UUID eventId, int eventVersion, Instant occurredAt, Payload payload)
        implements IntegrationEvent {

    public static final String TYPE = "OrderPlaced";

    @Override
    public String eventType() {
        return TYPE;
    }

    public record Payload(UUID orderId, long userId, List<Item> items, long totalCents) {
        public Payload {
            items = List.copyOf(items);
            if (items.isEmpty()) {
                throw new IllegalArgumentException("OrderPlaced requires at least one item");
            }
        }
    }

    public record Item(long productId, int quantity, long unitPriceCents) {
        public Item {
            if (productId <= 0 || quantity <= 0) {
                throw new IllegalArgumentException("Invalid product ID or quantity");
            }
        }
    }
}
