package com.fantastic.order.messaging;

import com.fantastic.order.config.OrderKafkaProperties;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OutboxEvent;
import com.fantastic.order.messaging.factory.EventFactory;
import com.fantastic.order.messaging.factory.OrderEventFactory;
import com.fantastic.order.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** The events order-service writes match contracts/events/OrderPlaced.json and OrderCancelled.json. */
@ExtendWith(MockitoExtension.class)
class OrderOutboxTest {

    static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");

    @Mock OutboxEventRepository repository;
    final JsonMapper json = JsonMapper.builder().build();
    OrderOutbox outbox;

    static OrderKafkaProperties properties(String orderTopic) {
        return new OrderKafkaProperties(
                new OrderKafkaProperties.Topics(orderTopic, "inventory-events", "user-events"),
                new OrderKafkaProperties.Relay(true, Duration.ofMillis(500), 100, Duration.ofSeconds(20)));
    }

    private OrderOutbox outbox(String orderTopic) {
        return new OrderOutbox(repository,
                new OrderEventFactory(new EventFactory(json), properties(orderTopic)));
    }

    @BeforeEach
    void create() {
        outbox = outbox("order-events");
        when(repository.save(any(OutboxEvent.class))).thenAnswer(call -> call.getArgument(0));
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

        OutboxEvent event = outbox.orderPlaced(order());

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
        OutboxEvent event = outbox.orderCancelled(order());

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
        OutboxEvent first = outbox.orderPlaced(order());
        OutboxEvent second = outbox.orderPlaced(order());

        assertNotEquals(first.getEventId(), second.getEventId());
        assertEquals(4, first.getEventId().version());
    }

    @Test void theTopicComesFromConfiguration() {
        OrderOutbox renamed = outbox("orders-v2");

        assertEquals("orders-v2", renamed.orderCancelled(order()).getTopic());
    }

    @Test void theEventIsSavedAsANewRow() {
        OutboxEvent event = outbox.orderPlaced(order());

        assertTrue(event.isNew());
        assertEquals(event.getEventId(), event.getId());
    }
}
