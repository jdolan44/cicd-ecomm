package com.fantastic.order.messaging;

import java.util.List;
import java.util.UUID;

/** contracts/events/OrderPlaced.json, version 1. Money in cents. */
public record OrderPlacedPayload(UUID orderId, long userId, List<Item> items, long totalCents) {

    public record Item(long productId, int quantity, long unitPriceCents) {
    }
}
