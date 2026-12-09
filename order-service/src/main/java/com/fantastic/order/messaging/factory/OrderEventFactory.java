package com.fantastic.order.messaging.factory;

import com.fantastic.order.config.OrderKafkaProperties;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OutboxEvent;
import com.fantastic.order.messaging.OrderCancelledPayload;
import com.fantastic.order.messaging.OrderPlacedPayload;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Builds the events order-service publishes on order-events, from an order
 * that the business logic (OrderService) has already created or changed.
 * Only maps the order to the contract (contracts/events/OrderPlaced.json,
 * OrderCancelled.json); it saves nothing and sends nothing.
 */
@Component
public class OrderEventFactory {

    public static final String ORDER_PLACED = "OrderPlaced";
    public static final String ORDER_CANCELLED = "OrderCancelled";
    static final int ORDER_PLACED_VERSION = 1;
    static final int ORDER_CANCELLED_VERSION = 1;

    private final EventFactory events;
    private final String topic;

    public OrderEventFactory(EventFactory events, OrderKafkaProperties properties) {
        this.events = events;
        this.topic = properties.topics().orderEvents();
    }

    public OutboxEvent orderPlaced(Order order) {
        List<OrderPlacedPayload.Item> items = order.getItems().stream()
                .map(item -> new OrderPlacedPayload.Item(
                        item.getProductId(), item.getQuantity(), item.getUnitPriceCents()))
                .toList();
        OrderPlacedPayload payload = new OrderPlacedPayload(
                order.getId(), order.getUserId(), items, order.getTotalCents());
        return create(order, ORDER_PLACED, ORDER_PLACED_VERSION, payload);
    }

    public OutboxEvent orderCancelled(Order order) {
        return create(order, ORDER_CANCELLED, ORDER_CANCELLED_VERSION, new OrderCancelledPayload(order.getId()));
    }

    // Keyed by order ID: all events of one order land on one partition, in order.
    private OutboxEvent create(Order order, String eventType, int eventVersion, Object payload) {
        return events.create(topic, order.getId().toString(), eventType, eventVersion, payload);
    }
}
