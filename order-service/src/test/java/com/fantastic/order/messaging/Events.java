package com.fantastic.order.messaging;

import java.util.UUID;

/** Builds event messages the way the other services send them (contracts/events). */
final class Events {

    private Events() {
    }

    static String envelope(UUID eventId, String eventType, String payloadJson) {
        return """
                {"eventId": "%s", "eventType": "%s", "eventVersion": 1,
                 "occurredAt": "2026-01-01T00:00:00Z", "payload": %s}""".formatted(eventId, eventType, payloadJson);
    }

    static String inventoryReserved(UUID eventId, UUID orderId) {
        return envelope(eventId, "InventoryReserved", """
                {"orderId": "%s", "reservationId": "%s", "items": [{"productId": 42, "quantity": 2}]}"""
                .formatted(orderId, UUID.randomUUID()));
    }

    static String inventoryReservationFailed(UUID eventId, UUID orderId, String reason) {
        return envelope(eventId, "InventoryReservationFailed", """
                {"orderId": "%s", "reason": "%s", "productIds": [42]}""".formatted(orderId, reason));
    }

    static String inventoryReleased(UUID eventId, UUID orderId) {
        return envelope(eventId, "InventoryReleased", """
                {"orderId": "%s", "reservationId": "%s"}""".formatted(orderId, UUID.randomUUID()));
    }

    static String userRegistered(UUID eventId, long userId) {
        return envelope(eventId, "UserRegistered", """
                {"userId": %d, "status": "ACTIVE"}""".formatted(userId));
    }

    static String userDeactivated(UUID eventId, long userId) {
        return envelope(eventId, "UserDeactivated", """
                {"userId": %d}""".formatted(userId));
    }
}
