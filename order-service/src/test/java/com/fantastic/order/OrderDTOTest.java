package com.fantastic.order;

import com.fantastic.order.dto.OrderDTO;
import com.fantastic.order.dto.OrderItemDTO;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrderDTOTest {

    static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");

    @Test void fromDescribesTheOrder() {
        Order order = new Order(7L);
        order.addItem(101L, 2, 1500L);
        order.addItem(102L, 1, 250L);
        ReflectionTestUtils.setField(order, "id", ORDER_ID);

        OrderDTO dto = OrderDTO.from(order);

        assertEquals(ORDER_ID, dto.id());
        assertEquals(7L, dto.userId());
        assertEquals(OrderStatus.PENDING, dto.status());
        assertEquals(3250L, dto.totalCents());
        assertEquals(order.getCreatedAt(), dto.createdAt());
        assertEquals(order.getUpdatedAt(), dto.updatedAt());
        assertNull(dto.rejectionReason());
        assertEquals(List.of(
                new OrderItemDTO(101L, 2, 1500L),
                new OrderItemDTO(102L, 1, 250L)), dto.items());
    }

    @Test void fromCarriesTheRejectionReason() {
        Order order = new Order(7L);
        order.addItem(101L, 1, 1500L);
        order.reject("OUT_OF_STOCK");

        OrderDTO dto = OrderDTO.from(order);

        assertEquals(OrderStatus.REJECTED, dto.status());
        assertEquals("OUT_OF_STOCK", dto.rejectionReason());
    }

    @Test void fromKeepsLineNumbersAsItemOrder() {
        Order order = new Order(7L);
        order.addItem(102L, 1, 250L);
        order.addItem(101L, 2, 1500L);

        assertEquals(List.of(102L, 101L),
                OrderDTO.from(order).items().stream().map(OrderItemDTO::productId).toList());
        assertEquals(1, order.getItems().get(0).getLineNumber());
        assertEquals(2, order.getItems().get(1).getLineNumber());
    }
}
