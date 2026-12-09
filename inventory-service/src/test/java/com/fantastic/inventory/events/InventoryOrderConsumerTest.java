package com.fantastic.inventory.events;

import com.fantastic.inventory.ProductService;
import com.fantastic.inventory.events.InventoryEventFactory.ReservedItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class InventoryOrderConsumerTest {
    private static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String PLACED = envelope("OrderPlaced", """
            {"orderId":"%s","userId":42,"totalCents":600,
             "items":[{"productId":42,"quantity":2,"unitPriceCents":300}]}
            """.formatted(ORDER_ID));
    private static final String CANCELLED = envelope("OrderCancelled", """
            {"orderId":"%s"}
            """.formatted(ORDER_ID));

    private final ProductService products = mock(ProductService.class);
    private final InventoryOrderConsumer consumer = new InventoryOrderConsumer(new EventDeserializer(new ObjectMapper()),
            List.of(new OrderPlacedHandler(products), new OrderCancelledHandler(products)));

    @Test
    void dispatchesPlacementAndCancellation() {
        consumer.consume(PLACED);
        consumer.consume(CANCELLED);

        verify(products).reserveInventory(ORDER_ID, List.of(new ReservedItem(42, 2)));
        verify(products).releaseInventory(ORDER_ID);
        verifyNoMoreInteractions(products);
    }

    @Test
    void ignoresTombstonesAndUnrelatedEvents() {
        consumer.consume(null);
        consumer.consume(envelope("OtherEvent", "{}"));
        verifyNoInteractions(products);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "[]", "{}", "{\"eventType\":\" \"}"})
    void rejectsMalformedEnvelopes(String message) {
        assertThrows(EventDeserializer.InvalidOrderEventException.class, () -> consumer.consume(message));
        verifyNoInteractions(products);
    }

    @Test
    void rejectsUnsupportedVersionsAndInvalidItems() {
        assertThrows(EventDeserializer.InvalidOrderEventException.class,
                () -> consumer.consume(PLACED.replace("\"eventVersion\":1", "\"eventVersion\":2")));
        assertThrows(EventDeserializer.InvalidOrderEventException.class,
                () -> consumer.consume(PLACED.replace("\"quantity\":2", "\"quantity\":0")));
        assertThrows(EventDeserializer.InvalidOrderEventException.class,
                () -> consumer.consume(PLACED.replace("\"unitPriceCents\":300", "\"unitPriceCents\":\"unknown\"")));
        assertThrows(EventDeserializer.InvalidOrderEventException.class,
                () -> consumer.consume(envelope("OrderPlaced", """
                        {"orderId":"%s","userId":42,"totalCents":0,"items":[]}
                        """.formatted(ORDER_ID))));
        verifyNoInteractions(products);
    }

    @Test
    void databaseFailureReachesTheKafkaContainer() {
        var failure = new IllegalStateException("Database unavailable");
        doThrow(failure).when(products).releaseInventory(ORDER_ID);

        assertSame(failure, assertThrows(IllegalStateException.class, () -> consumer.consume(CANCELLED)));
    }

    private static String envelope(String type, String payload) {
        return """
                {"eventId":"00000000-0000-0000-0000-000000000002","eventType":"%s","eventVersion":1,
                 "occurredAt":"2026-01-01T00:00:00Z","payload":%s}
                """.formatted(type, payload);
    }
}
