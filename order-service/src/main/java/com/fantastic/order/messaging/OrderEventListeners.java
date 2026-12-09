package com.fantastic.order.messaging;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * The Kafka entry points. Each message is handed, as the raw JSON string, to
 * a handler that does its work in one database transaction; if that throws,
 * the listener's error handler (KafkaConfig) retries or skips the message.
 * The consumer group is spring.kafka.consumer.group-id (order-service, the
 * group the order-service KafkaUser may read with).
 */
@Component
public class OrderEventListeners {

    private final InventoryEventHandler inventoryEvents;
    private final UserEventHandler userEvents;

    public OrderEventListeners(InventoryEventHandler inventoryEvents, UserEventHandler userEvents) {
        this.inventoryEvents = inventoryEvents;
        this.userEvents = userEvents;
    }

    @KafkaListener(topics = "${order.kafka.topics.inventory-events:inventory-events}")
    public void onInventoryEvent(String message) {
        inventoryEvents.handle(message);
    }

    @KafkaListener(topics = "${order.kafka.topics.user-events:user-events}")
    public void onUserEvent(String message) {
        userEvents.handle(message);
    }
}
