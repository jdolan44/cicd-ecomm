package com.fantastic.order;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderValidationException;
import com.fantastic.order.dto.OrderDTO;
import com.fantastic.order.dto.OrderItemDTO;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrderDTOTest {

    /** Readable fixed IDs: uuid(42) is 00000000-0000-0000-0000-000000000042. */
    private static UUID uuid(int n) {
        return UUID.fromString(String.format("00000000-0000-0000-0000-%012d", n));
    }

    /** What a client sends: only the user and the items. */
    private static OrderDTO request(UUID userId, List<OrderItemDTO> items) {
        return new OrderDTO(null, userId, null, null, null, null, items);
    }

    // toOrder tests

    @Test void toOrderBuildsPendingOrderWithItemsAndTotal() {
        OrderDTO request = request(uuid(7), List.of(
                new OrderItemDTO(uuid(101), 2, 1500L),
                new OrderItemDTO(uuid(102), 1, 250L)));

        Order order = request.toOrder();

        assertNull(order.getId());
        assertEquals(uuid(7), order.getUserId());
        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(3250L, order.getTotalCents());
        assertNotNull(order.getCreatedAt());
        assertEquals(order.getCreatedAt(), order.getUpdatedAt());

        assertEquals(2, order.getItems().size());
        assertSame(order, order.getItems().get(0).getOrder());
        assertEquals(1, order.getItems().get(0).getLineNumber());
        assertEquals(uuid(101), order.getItems().get(0).getProductId());
        assertEquals(2, order.getItems().get(0).getQuantity());
        assertEquals(1500L, order.getItems().get(0).getUnitPriceCents());
        assertEquals(2, order.getItems().get(1).getLineNumber());
        assertEquals(uuid(102), order.getItems().get(1).getProductId());
    }

    @Test void toOrderRejectsTotalThatOverflows() {
        OrderDTO request = request(uuid(7), List.of(
                new OrderItemDTO(uuid(101), 1, Long.MAX_VALUE),
                new OrderItemDTO(uuid(102), 1, 1L)));

        OrderValidationException failure =
                assertThrows(OrderValidationException.class, request::toOrder);

        assertEquals("Order total is too large", failure.getMessage());
    }

    @Test void toOrderRejectsLineThatOverflows() {
        OrderDTO request = request(uuid(7), List.of(
                new OrderItemDTO(uuid(101), 2, Long.MAX_VALUE)));

        assertThrows(OrderValidationException.class, request::toOrder);
    }

    @Test void toOrderIgnoresFieldsTheServiceOwns() {
        OrderDTO request = new OrderDTO(
                uuid(42), uuid(7), OrderStatus.CONFIRMED, 1L,
                Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2020-01-01T00:00:00Z"),
                List.of(new OrderItemDTO(uuid(101), 2, 1500L)));

        Order order = request.toOrder();

        assertNull(order.getId());
        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(3000L, order.getTotalCents());
        assertTrue(order.getCreatedAt().isAfter(Instant.parse("2020-01-01T00:00:00Z")));
    }

    // from tests

    @Test void fromDescribesTheOrder() {
        Order order = new Order(uuid(7));
        order.addItem(uuid(101), 2, 1500L);
        order.addItem(uuid(102), 1, 250L);
        ReflectionTestUtils.setField(order, "id", uuid(42));

        OrderDTO dto = OrderDTO.from(order);

        assertEquals(uuid(42), dto.id());
        assertEquals(uuid(7), dto.userId());
        assertEquals(OrderStatus.PENDING, dto.status());
        assertEquals(3250L, dto.totalCents());
        assertEquals(order.getCreatedAt(), dto.createdAt());
        assertEquals(order.getUpdatedAt(), dto.updatedAt());
        assertEquals(List.of(
                new OrderItemDTO(uuid(101), 2, 1500L),
                new OrderItemDTO(uuid(102), 1, 250L)), dto.items());
    }
}
