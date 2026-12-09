package com.fantastic.order;

import com.fantastic.order.controller.OrderController;
import com.fantastic.order.dto.OrderDTO;
import com.fantastic.order.dto.OrderItemDTO;
import com.fantastic.order.dto.PlaceOrderItemRequest;
import com.fantastic.order.dto.PlaceOrderRequest;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderConflictException;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.service.OrderLine;
import com.fantastic.order.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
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
    private static PlaceOrderRequest request(long userId, List<PlaceOrderItemRequest> items) {
        return new PlaceOrderRequest(userId, items);
    }

    private ResponseEntity<OrderDTO> placeOrderWithRequestContext(PlaceOrderRequest request) {
        MockHttpServletRequest servletRequest =
                new MockHttpServletRequest("POST", "/api/v1/orders");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(servletRequest));
        try {
            return controller.placeOrder(request);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    /** An order as the service returns it: the ID is set as the database would. */
    private static Order savedOrder(UUID id) {
        Order order = new Order(7L);
        order.addItem(101L, 2, 1500L);
        ReflectionTestUtils.setField(order, "id", id);
        return order;
    }

    private static void assertDescribes(Order order, OrderDTO response) {
        assertEquals(order.getId(), response.id());
        assertEquals(7L, response.userId());
        assertEquals(OrderStatus.PENDING, response.status());
        assertEquals(3000L, response.totalCents());
        assertEquals(order.getCreatedAt(), response.createdAt());
        assertEquals(order.getUpdatedAt(), response.updatedAt());
        assertEquals(List.of(new OrderItemDTO(101L, 2, 1500L)), response.items());
    }

    // placeOrder tests

    @Test void placeOrderReturnsCreatedWithLocationAndBody() {
        Order saved = savedOrder(uuid(42));
        when(service.placeOrder(anyLong(), anyList())).thenReturn(saved);

        ResponseEntity<OrderDTO> result = placeOrderWithRequestContext(
                request(7L, List.of(new PlaceOrderItemRequest(101L, 2))));

        assertEquals(HttpStatus.CREATED, result.getStatusCode());
        assertEquals(URI.create("http://localhost/api/v1/orders/" + uuid(42)),
                result.getHeaders().getLocation());
        assertDescribes(saved, result.getBody());
    }

    @Test void placeOrderPassesTheUserAndLinesToTheService() {
        when(service.placeOrder(anyLong(), anyList())).thenReturn(savedOrder(uuid(42)));

        placeOrderWithRequestContext(request(9L, List.of(
                new PlaceOrderItemRequest(101L, 2),
                new PlaceOrderItemRequest(102L, 1))));

        verify(service).placeOrder(9L, List.of(new OrderLine(101L, 2), new OrderLine(102L, 1)));
    }

    @Test void placeOrderPropagatesRejection() {
        OrderRejectedException rejection = OrderRejectedException.userNotFound(9L);
        when(service.placeOrder(anyLong(), anyList())).thenThrow(rejection);

        assertSame(rejection, assertThrows(OrderRejectedException.class,
                () -> controller.placeOrder(request(9L, List.of(new PlaceOrderItemRequest(101L, 1))))));
    }

    // cancelOrder tests

    @Test void cancelOrderReturnsTheCancelledOrder() {
        Order order = savedOrder(uuid(42));
        order.confirm();
        order.cancel();
        when(service.cancelOrder(uuid(42))).thenReturn(order);

        OrderDTO response = controller.cancelOrder(uuid(42));

        assertEquals(uuid(42), response.id());
        assertEquals(OrderStatus.CANCELLED, response.status());
    }

    @Test void cancelOrderPropagatesConflict() {
        OrderConflictException conflict = OrderConflictException.cannotCancel(uuid(42), OrderStatus.PENDING);
        when(service.cancelOrder(uuid(42))).thenThrow(conflict);

        assertSame(conflict, assertThrows(OrderConflictException.class, () -> controller.cancelOrder(uuid(42))));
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
