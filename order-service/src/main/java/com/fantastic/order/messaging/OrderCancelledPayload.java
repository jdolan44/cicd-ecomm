package com.fantastic.order.messaging;

import java.util.UUID;

/** contracts/events/OrderCancelled.json, version 1. */
public record OrderCancelledPayload(UUID orderId) {
}
