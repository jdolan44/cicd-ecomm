package com.fantastic.order.messaging;

import com.fantastic.order.config.OrderKafkaProperties;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderEvent;
import com.fantastic.order.messaging.factory.OrderEventFactory;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The events order-service writes match contracts/events/OrderPlaced.json and OrderCancelled.json. */
class OrderEventFactoryTest {

    static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");

    final JsonMapper json = JsonMapper.builder().build();
    final OrderEventFactory factory = factory("order-events");

    static OrderKafkaProperties properties(String orderTopic) {
        return new OrderKafkaProperties(
                new OrderKafkaProperties.Topics(orderTopic, "inventory-events", "user-events"),
                new OrderKafkaProperties.Relay(true, Duration.ofMillis(500), 100, Duration.ofSeconds(20)));
    }

    private OrderEventFactory factory(String orderTopic) {
        return new OrderEventFactory(json, properties(orderTopic));
    }

    private static Order order() {
        Order order = new Order(7L);
        order.addItem(101L, 2, 1500L);
        order.addItem(102L, 1, 250L);
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        return order;
    }

    @Test void orderPlacedCarriesTheContractFields() {
        Instant before = Instant.now();

        OrderEvent event = factory.createOrderPlaced(order());

        assertEquals("order-events", event.getTopic());
        assertEquals(ORDER_ID.toString(), event.getMessageKey());
        assertNull(event.getPublishedAt());

        JsonNode envelope = json.readTree(event.getPayload());
        assertEquals(event.getEventId().toString(), envelope.get("eventId").asString());
        assertEquals("OrderPlaced", envelope.get("eventType").asString());
        assertEquals(1, envelope.get("eventVersion").asInt());
        assertFalse(Instant.parse(envelope.get("occurredAt").asString()).isBefore(before));

        JsonNode payload = envelope.get("payload");
        assertEquals(ORDER_ID.toString(), payload.get("orderId").asString());
        assertEquals(7L, payload.get("userId").asLong());
        assertEquals(3250L, payload.get("totalCents").asLong());
        assertTrue(payload.get("totalCents").isIntegralNumber(), "money must be an integer number of cents");
        assertEquals(2, payload.get("items").size());
        JsonNode first = payload.get("items").get(0);
        assertEquals(101L, first.get("productId").asLong());
        assertEquals(2, first.get("quantity").asInt());
        assertEquals(1500L, first.get("unitPriceCents").asLong());
        assertTrue(first.get("unitPriceCents").isIntegralNumber());
        assertEquals(102L, payload.get("items").get(1).get("productId").asLong());
    }

    @Test void orderCancelledCarriesOnlyTheOrderId() {
        OrderEvent event = factory.createOrderCancelled(order());

        assertEquals("order-events", event.getTopic());
        assertEquals(ORDER_ID.toString(), event.getMessageKey());

        JsonNode envelope = json.readTree(event.getPayload());
        assertEquals(event.getEventId().toString(), envelope.get("eventId").asString());
        assertEquals("OrderCancelled", envelope.get("eventType").asString());
        assertEquals(1, envelope.get("eventVersion").asInt());
        assertEquals(1, envelope.get("payload").size());
        assertEquals(ORDER_ID.toString(), envelope.get("payload").get("orderId").asString());
    }

    @Test void everyEventGetsItsOwnRandomId() {
        OrderEvent first = factory.createOrderPlaced(order());
        OrderEvent second = factory.createOrderPlaced(order());

        assertNotEquals(first.getEventId(), second.getEventId());
        assertEquals(4, first.getEventId().version());
    }

    @Test void theTopicComesFromConfiguration() {
        OrderEventFactory renamed = factory("orders-v2");

        assertEquals("orders-v2", renamed.createOrderCancelled(order()).getTopic());
    }

    @Test void theEventIsANewOutboxRow() {
        OrderEvent event = factory.createOrderPlaced(order());

        assertTrue(event.isNew());
        assertEquals(event.getEventId(), event.getId());
    }

    /** Read back the way inventory-service reads them: into the contract records, ignoring eventType. */
    @Test void theEventsReadBackAsTheContractRecords() {
        JsonMapper reader = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();

        OrderEvent placedRow = factory.createOrderPlaced(order());
        OrderPlaced placed = reader.readValue(placedRow.getPayload(), OrderPlaced.class);
        assertEquals(OrderPlaced.TYPE, placed.eventType());
        assertEquals(placedRow.getEventId(), placed.eventId());
        assertEquals(OrderPlaced.VERSION, placed.eventVersion());
        assertNotNull(placed.occurredAt());
        assertEquals(new OrderPlaced.Payload(ORDER_ID, 7L, List.of(
                        new OrderPlaced.Item(101L, 2, 1500L), new OrderPlaced.Item(102L, 1, 250L)), 3250L),
                placed.payload());

        OrderCancelled cancelled = reader.readValue(factory.createOrderCancelled(order()).getPayload(),
                OrderCancelled.class);
        assertEquals(OrderCancelled.TYPE, cancelled.eventType());
        assertEquals(new OrderCancelled.Payload(ORDER_ID), cancelled.payload());
    }
}
