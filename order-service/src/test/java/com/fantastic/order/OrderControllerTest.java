package com.fantastic.order;

import com.fantastic.order.controller.OrderController;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.service.OrderService;
import com.fantastic.order.dto.OrderDTO;
import com.fantastic.order.dto.OrderItemDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderControllerTest {
    @Mock OrderService service;
    @InjectMocks OrderController controller;

    /** Readable fixed IDs: uuid(42) is 00000000-0000-0000-0000-000000000042. */
    private static UUID uuid(int n) {
        return UUID.fromString(String.format("00000000-0000-0000-0000-%012d", n));
    }

    /** What a client sends: only the user and the items. */
    private static OrderDTO request(UUID userId, List<OrderItemDTO> items) {
        return new OrderDTO(null, userId, null, null, null, null, items);
    }

    /** An order as the service returns it: the ID is set as the database would. */
    private static Order savedOrder(UUID id) {
        Order order = new Order(uuid(7));
        order.addItem(uuid(101), 2, 1500L);
        ReflectionTestUtils.setField(order, "id", id);
        return order;
    }

    private static void assertDescribes(Order order, OrderDTO response) {
        assertEquals(order.getId(), response.id());
        assertEquals(uuid(7), response.userId());
        assertEquals(OrderStatus.PENDING, response.status());
        assertEquals(3000L, response.totalCents());
        assertEquals(order.getCreatedAt(), response.createdAt());
        assertEquals(order.getUpdatedAt(), response.updatedAt());
        assertEquals(List.of(new OrderItemDTO(uuid(101), 2, 1500L)), response.items());
    }

    // placeOrder tests

    @Test void placeOrderReturnsCreatedWithLocationAndBody() {
        Order saved = savedOrder(uuid(42));
        when(service.placeOrder(any(Order.class))).thenReturn(saved);

        ResponseEntity<OrderDTO> result = controller.placeOrder(
                request(uuid(7), List.of(new OrderItemDTO(uuid(101), 2, 1500L))));

        assertEquals(HttpStatus.CREATED, result.getStatusCode());
        assertEquals(URI.create("/api/orders/" + uuid(42)), result.getHeaders().getLocation());
        assertDescribes(saved, result.getBody());
    }

    @Test void placeOrderPassesTheRequestedOrderToTheService() {
        when(service.placeOrder(any(Order.class))).thenReturn(savedOrder(uuid(42)));

        controller.placeOrder(request(uuid(9), List.of(
                new OrderItemDTO(uuid(101), 2, 1500L),
                new OrderItemDTO(uuid(102), 1, 250L))));

        ArgumentCaptor<Order> placed = ArgumentCaptor.forClass(Order.class);
        verify(service).placeOrder(placed.capture());
        assertEquals(uuid(9), placed.getValue().getUserId());
        assertEquals(OrderStatus.PENDING, placed.getValue().getStatus());
        assertEquals(3250L, placed.getValue().getTotalCents());
        assertEquals(2, placed.getValue().getItems().size());
    }

    // getOrderById tests

    @Test void getOrderByIdReturnsServiceOrder() {
        Order order = savedOrder(uuid(42));
        when(service.getOrderById(uuid(42))).thenReturn(order);

        assertDescribes(order, controller.getOrderById(uuid(42)));
    }

    @Test void getOrderByIdPropagatesNotFound() {
        OrderNotFoundException failure = new OrderNotFoundException(uuid(42));
        when(service.getOrderById(uuid(42))).thenThrow(failure);
        assertSame(failure, assertThrows(OrderNotFoundException.class, () -> controller.getOrderById(uuid(42))));
    }

    // listOrders tests

    @Test void listOrdersWithoutStatusReturnsServiceOrders() {
        when(service.listOrders(null)).thenReturn(List.of(savedOrder(uuid(1)), savedOrder(uuid(2))));

        List<OrderDTO> responses = controller.listOrders(null);

        assertEquals(List.of(uuid(1), uuid(2)), responses.stream().map(OrderDTO::id).toList());
    }

    @Test void listOrdersPassesStatusToService() {
        Order order = savedOrder(uuid(1));
        when(service.listOrders(OrderStatus.PENDING)).thenReturn(List.of(order));

        List<OrderDTO> responses = controller.listOrders(OrderStatus.PENDING);

        assertEquals(1, responses.size());
        assertDescribes(order, responses.get(0));
    }

    @Test void listOrdersReturnsEmptyList() {
        when(service.listOrders(OrderStatus.CANCELLED)).thenReturn(List.of());

        assertEquals(List.of(), controller.listOrders(OrderStatus.CANCELLED));
    }
}
