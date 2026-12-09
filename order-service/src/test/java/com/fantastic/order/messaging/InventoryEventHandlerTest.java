package com.fantastic.order.messaging;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.entity.ProcessedEvent;
import com.fantastic.order.exception.MalformedEventException;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryEventHandlerTest {

    static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");
    static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    @Mock OrderRepository orders;
    @Mock ProcessedEventRepository processed;
    InventoryEventHandler handler;
    Order order;

    @BeforeEach
    void create() {
        handler = new InventoryEventHandler(orders, processed, JsonMapper.builder().build());
        order = new Order(7L);
        order.addItem(101L, 2, 1500L);
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
    }

    private void orderExists() {
        when(orders.findById(ORDER_ID)).thenReturn(Optional.of(order));
    }

    private ProcessedEvent recorded() {
        ArgumentCaptor<ProcessedEvent> saved = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processed).save(saved.capture());
        return saved.getValue();
    }

    @Test void inventoryReservedConfirmsAPendingOrder() {
        orderExists();

        handler.handle(Events.inventoryReserved(EVENT_ID, ORDER_ID));

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertEquals(EVENT_ID, recorded().getEventId());
        assertEquals("InventoryReserved", recorded().getEventType());
    }

    @Test void reservationFailedRejectsAPendingOrderWithTheReason() {
        orderExists();

        handler.handle(Events.inventoryReservationFailed(EVENT_ID, ORDER_ID, "OUT_OF_STOCK"));

        assertEquals(OrderStatus.REJECTED, order.getStatus());
        assertEquals("OUT_OF_STOCK", order.getRejectionReason());
        assertEquals(EVENT_ID, recorded().getEventId());
    }

    @Test void aRedeliveredEventChangesNothing() {
        when(processed.existsById(EVENT_ID)).thenReturn(true);

        handler.handle(Events.inventoryReservationFailed(EVENT_ID, ORDER_ID, "OUT_OF_STOCK"));

        assertEquals(OrderStatus.PENDING, order.getStatus());
        verifyNoInteractions(orders);
        verify(processed, never()).save(any());
    }

    @Test void aSecondOutcomeForTheSameOrderDoesNotUndoTheFirst() {
        orderExists();
        order.confirm();

        handler.handle(Events.inventoryReservationFailed(EVENT_ID, ORDER_ID, "OUT_OF_STOCK"));

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertNull(order.getRejectionReason());
        assertEquals(EVENT_ID, recorded().getEventId());
    }

    @Test void inventoryReservedForACancelledOrderLeavesItCancelled() {
        orderExists();
        order.confirm();
        order.cancel();

        handler.handle(Events.inventoryReserved(EVENT_ID, ORDER_ID));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
    }

    @Test void inventoryReleasedIsRecordedAndLeavesTheOrderCancelled() {
        orderExists();
        order.confirm();
        order.cancel();

        handler.handle(Events.inventoryReleased(EVENT_ID, ORDER_ID));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals("InventoryReleased", recorded().getEventType());
    }

    @Test void anEventForAnUnknownOrderIsRecordedSoItIsNotRetried() {
        when(orders.findById(ORDER_ID)).thenReturn(Optional.empty());

        handler.handle(Events.inventoryReserved(EVENT_ID, ORDER_ID));

        assertEquals(EVENT_ID, recorded().getEventId());
    }

    @Test void otherEventTypesAreIgnored() {
        handler.handle(Events.envelope(EVENT_ID, "StockAdjusted", "{\"productId\": 42}"));

        verifyNoInteractions(orders, processed);
    }

    @Test void unknownPayloadFieldsAreIgnored() {
        orderExists();

        handler.handle(Events.envelope(EVENT_ID, "InventoryReserved", """
                {"orderId": "%s", "warehouse": "east", "items": []}""".formatted(ORDER_ID)));

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
    }

    @Test void anEventWithoutAnOrderIdIsMalformed() {
        assertThrows(MalformedEventException.class,
                () -> handler.handle(Events.envelope(EVENT_ID, "InventoryReserved", "{\"reservationId\": null}")));

        verifyNoInteractions(orders);
        verify(processed, never()).save(any());
    }

    @Test void anOrderIdThatIsNotAUuidIsMalformed() {
        assertThrows(MalformedEventException.class,
                () -> handler.handle(Events.envelope(EVENT_ID, "InventoryReserved", "{\"orderId\": \"order-1\"}")));

        verifyNoInteractions(orders);
    }

    @Test void aMessageThatIsNotJsonIsMalformed() {
        assertThrows(MalformedEventException.class, () -> handler.handle("not json"));

        verifyNoInteractions(orders, processed);
    }

    @Test void anEnvelopeWithoutAnEventIdIsMalformed() {
        assertThrows(MalformedEventException.class, () -> handler.handle("""
                {"eventType": "InventoryReserved", "payload": {"orderId": "%s"}}""".formatted(ORDER_ID)));

        verifyNoInteractions(orders, processed);
    }

    @Test void anEnvelopeWithoutATypeOrPayloadIsMalformed() {
        assertThrows(MalformedEventException.class, () -> handler.handle("""
                {"eventId": "%s", "payload": {}}""".formatted(EVENT_ID)));
        assertThrows(MalformedEventException.class, () -> handler.handle("""
                {"eventId": "%s", "eventType": "InventoryReserved"}""".formatted(EVENT_ID)));
        assertThrows(MalformedEventException.class, () -> handler.handle("""
                {"eventId": "%s", "eventType": "InventoryReserved", "payload": null}""".formatted(EVENT_ID)));
        assertThrows(MalformedEventException.class, () -> handler.handle("null"));

        verifyNoInteractions(orders, processed);
    }
}
