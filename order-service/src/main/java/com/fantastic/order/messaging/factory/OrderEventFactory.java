package com.fantastic.order.messaging.factory;

import com.fantastic.order.config.OrderKafkaProperties;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderEvent;
import com.fantastic.order.messaging.OrderCancelled;
import com.fantastic.order.messaging.OrderPlaced;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the events order-service publishes on order-events, from an order
 * that the business logic (OrderService) has already created or changed.
 * Maps the order to the contract (contracts/events/OrderPlaced.json,
 * OrderCancelled.json), wraps it in the envelope every event shares and turns
 * it into an outbox row; it saves nothing and sends nothing.
 */
@Component
public class OrderEventFactory {

    private final JsonMapper json;
    private final String topic;

    public OrderEventFactory(JsonMapper json, OrderKafkaProperties properties) {
        this.json = json;
        this.topic = properties.topics().orderEvents();
    }

    public OrderEvent createOrderPlaced(Order order) {
        List<OrderPlaced.Item> items = order.getItems().stream()
                .map(item -> new OrderPlaced.Item(
                        item.getProductId(), item.getQuantity(), item.getUnitPriceCents()))
                .toList();
        OrderPlaced.Payload payload = new OrderPlaced.Payload(
                order.getId(), order.getUserId(), items, order.getTotalCents());
        return create(order, OrderPlaced.TYPE, OrderPlaced.VERSION, payload);
    }

    public OrderEvent createOrderCancelled(Order order) {
        return create(order, OrderCancelled.TYPE, OrderCancelled.VERSION, new OrderCancelled.Payload(order.getId()));
    }

    /**
     * Wraps the payload in the envelope (contracts/events). occurredAt is an
     * ISO-8601 instant, written as a string so its format never depends on
     * Jackson settings. Keyed by order ID: all events of one order land on
     * one partition, in order.
     *
     * @param eventVersion the payload's version; a breaking change gets a new one
     * @param payload      the event-specific data, serialised to JSON as it is
     */
    private OrderEvent create(Order order, String eventType, int eventVersion, Object payload) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", eventType);
        envelope.put("eventVersion", eventVersion);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("payload", payload);
        return new OrderEvent(eventId, topic, order.getId().toString(), json.writeValueAsString(envelope));
    }
}
