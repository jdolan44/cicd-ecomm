package com.fantastic.inventory.events;

import com.fantastic.inventory.entity.InventoryEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class InventoryEventFactory {

    private final ObjectMapper objectMapper;
    private final String topic;

    public InventoryEventFactory(ObjectMapper objectMapper,
                                 @Value("${inventory.kafka.topic:inventory-events}") String topic) {
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    public InventoryEvent createInventoryReserved(
            UUID orderId, UUID reservationId, List<ReservedItem> items) {
        return create(orderId, "InventoryReserved", Map.of(
                "orderId", orderId,
                "reservationId", reservationId,
                "items", List.copyOf(items)));
    }

    public InventoryEvent createInventoryReservationFailed(
            UUID orderId, String reason, List<Long> productIds) {
        return create(orderId, "InventoryReservationFailed", Map.of(
                "orderId", orderId,
                "reason", reason,
                "productIds", List.copyOf(productIds)));
    }

    public InventoryEvent createInventoryReleased(UUID orderId, UUID reservationId) {
        return create(orderId, "InventoryReleased", Map.of(
                "orderId", orderId,
                "reservationId", reservationId));
    }

    private InventoryEvent create(UUID orderId, String eventType, Map<String, ?> payload) {
        UUID eventId = UUID.randomUUID();
        Instant occurredAt = Instant.now();
        String serializedPayload = objectMapper.writeValueAsString(Map.of(
                "eventId", eventId,
                "eventType", eventType,
                "eventVersion", 1,
                "occurredAt", occurredAt.toString(),
                "payload", payload));
        return new InventoryEvent(eventId, orderId, eventType, occurredAt, topic, serializedPayload);
    }

    public record ReservedItem(long productId, int quantity) {
    }
}
