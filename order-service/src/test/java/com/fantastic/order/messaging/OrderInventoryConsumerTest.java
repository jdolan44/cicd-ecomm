package com.fantastic.order.messaging;

import com.fantastic.order.exception.MalformedEventException;
import com.fantastic.order.service.OrderService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/**
 * inventory-events are read and dispatched to the handler for their type,
 * which hands them to OrderService. What the service then does with the order
 * is tested in OrderServiceTest.
 */
class OrderInventoryConsumerTest {

    static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");
    static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    final OrderService orders = mock(OrderService.class);
    final OrderInventoryConsumer consumer = new OrderInventoryConsumer(
            new EventDeserializer(JsonMapper.builder().build()),
            List.of(new InventoryReservedHandler(orders),
                    new InventoryReservationFailedHandler(orders),
                    new InventoryReleasedHandler(orders)));

    @Test void inventoryReservedConfirmsTheOrder() {
        consumer.consume(Events.inventoryReserved(EVENT_ID, ORDER_ID));

        verify(orders).confirmOrder(EVENT_ID, ORDER_ID);
        verifyNoMoreInteractions(orders);
    }

    @Test void reservationFailedRejectsTheOrderWithTheReason() {
        consumer.consume(Events.inventoryReservationFailed(EVENT_ID, ORDER_ID, "OUT_OF_STOCK"));

        verify(orders).rejectOrder(EVENT_ID, ORDER_ID, "OUT_OF_STOCK");
        verifyNoMoreInteractions(orders);
    }

    @Test void reservationFailedWithoutAReasonStillRejects() {
        consumer.consume(Events.envelope(EVENT_ID, "InventoryReservationFailed",
                "{\"orderId\": \"%s\"}".formatted(ORDER_ID)));

        verify(orders).rejectOrder(EVENT_ID, ORDER_ID, null);
    }

    @Test void inventoryReleasedIsRecorded() {
        consumer.consume(Events.inventoryReleased(EVENT_ID, ORDER_ID));

        verify(orders).recordInventoryReleased(EVENT_ID, ORDER_ID);
        verifyNoMoreInteractions(orders);
    }

    @Test void otherEventTypesAreIgnored() {
        consumer.consume(Events.envelope(EVENT_ID, "StockAdjusted", "{\"productId\": 42}"));
        consumer.consume(Events.userRegistered(EVENT_ID, 7L));

        verifyNoInteractions(orders);
    }

    @Test void unknownPayloadFieldsAreIgnored() {
        consumer.consume(Events.envelope(EVENT_ID, "InventoryReserved", """
                {"orderId": "%s", "warehouse": "east", "items": []}""".formatted(ORDER_ID)));

        verify(orders).confirmOrder(EVENT_ID, ORDER_ID);
    }

    @Test void anEventWithoutAnOrderIdIsMalformed() {
        assertThrows(MalformedEventException.class,
                () -> consumer.consume(Events.envelope(EVENT_ID, "InventoryReserved", "{\"reservationId\": null}")));

        verifyNoInteractions(orders);
    }

    @Test void anOrderIdThatIsNotAUuidIsMalformed() {
        assertThrows(MalformedEventException.class,
                () -> consumer.consume(Events.envelope(EVENT_ID, "InventoryReserved", "{\"orderId\": \"order-1\"}")));

        verifyNoInteractions(orders);
    }

    @Test void aMessageThatIsNotJsonIsMalformed() {
        assertThrows(MalformedEventException.class, () -> consumer.consume("not json"));

        verifyNoInteractions(orders);
    }

    @Test void anEnvelopeWithoutAnEventIdIsMalformed() {
        assertThrows(MalformedEventException.class, () -> consumer.consume("""
                {"eventType": "InventoryReserved", "payload": {"orderId": "%s"}}""".formatted(ORDER_ID)));

        verifyNoInteractions(orders);
    }

    @Test void anEnvelopeWithoutATypeOrPayloadIsMalformed() {
        assertThrows(MalformedEventException.class, () -> consumer.consume("""
                {"eventId": "%s", "payload": {}}""".formatted(EVENT_ID)));
        assertThrows(MalformedEventException.class, () -> consumer.consume("""
                {"eventId": "%s", "eventType": "InventoryReserved"}""".formatted(EVENT_ID)));
        assertThrows(MalformedEventException.class, () -> consumer.consume("""
                {"eventId": "%s", "eventType": "InventoryReserved", "payload": null}""".formatted(EVENT_ID)));
        assertThrows(MalformedEventException.class, () -> consumer.consume("null"));

        verifyNoInteractions(orders);
    }

    @Test void aServiceFailureReachesTheKafkaContainer() {
        IllegalStateException failure = new IllegalStateException("Database unavailable");
        doThrow(failure).when(orders).confirmOrder(EVENT_ID, ORDER_ID);

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> consumer.consume(Events.inventoryReserved(EVENT_ID, ORDER_ID))));
    }
}
