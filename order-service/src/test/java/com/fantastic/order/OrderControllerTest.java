package com.fantastic.order;

import com.fantastic.order.controller.OrderController;
import com.fantastic.order.dto.OrderDTO;
import com.fantastic.order.dto.OrderItemDTO;
import com.fantastic.order.dto.OrderItemRequest;
import com.fantastic.order.dto.OrderRequest;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderConflictException;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.service.Customer;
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
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderControllerTest {
    static final Jwt TOKEN = TestTokens.jwtFor(TestTokens.ALICE);
    static final Customer CUSTOMER = TestTokens.customerOf(TestTokens.ALICE);

    @Mock OrderService service;
    @InjectMocks OrderController controller;

    /** Readable fixed IDs: uuid(42) is 00000000-0000-0000-0000-000000000042. */
    private static UUID uuid(int n) {
        return UUID.fromString(String.format("00000000-0000-0000-0000-%012d", n));
    }

    /** What a client sends: only the items. */
    private static OrderRequest request(List<OrderItemRequest> items) {
        return new OrderRequest(items);
    }

    private ResponseEntity<OrderDTO> placeOrderWithRequestContext(OrderRequest request) {
        MockHttpServletRequest servletRequest =
                new MockHttpServletRequest("POST", "/api/v1/orders");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(servletRequest));
        try {
            return controller.placeOrder(TOKEN, request);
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

    @Test void theCustomerIsTheTokensIssuerAndSubject() {
        assertEquals(CUSTOMER, Customer.of(TOKEN));
    }

    // placeOrder tests

    @Test void placeOrderReturnsCreatedWithLocationAndBody() {
        Order saved = savedOrder(uuid(42));
        when(service.placeOrder(any(Customer.class), anyList())).thenReturn(saved);

        ResponseEntity<OrderDTO> result = placeOrderWithRequestContext(
                request(List.of(new OrderItemRequest(101L, 2))));

        assertEquals(HttpStatus.CREATED, result.getStatusCode());
        assertEquals(URI.create("http://localhost/api/v1/orders/" + uuid(42)),
                result.getHeaders().getLocation());
        assertDescribes(saved, result.getBody());
    }

    @Test void placeOrderPassesTheTokensCustomerAndLinesToTheService() {
        when(service.placeOrder(any(Customer.class), anyList())).thenReturn(savedOrder(uuid(42)));

        placeOrderWithRequestContext(request(List.of(
                new OrderItemRequest(101L, 2),
                new OrderItemRequest(102L, 1))));

        verify(service).placeOrder(CUSTOMER, List.of(new OrderLine(101L, 2), new OrderLine(102L, 1)));
    }

    @Test void placeOrderPropagatesRejection() {
        OrderRejectedException rejection = OrderRejectedException.customerNotRegistered();
        when(service.placeOrder(any(Customer.class), anyList())).thenThrow(rejection);

        assertSame(rejection, assertThrows(OrderRejectedException.class,
                () -> controller.placeOrder(TOKEN, request(List.of(new OrderItemRequest(101L, 1))))));
    }

    // cancelOrder tests

    @Test void cancelOrderReturnsTheCancelledOrder() {
        Order order = savedOrder(uuid(42));
        order.confirm();
        order.cancel();
        when(service.cancelOrder(CUSTOMER, uuid(42))).thenReturn(order);

        OrderDTO response = controller.cancelOrder(TOKEN, uuid(42));

        assertEquals(uuid(42), response.id());
        assertEquals(OrderStatus.CANCELLED, response.status());
    }

    @Test void cancelOrderPropagatesConflict() {
        OrderConflictException conflict = OrderConflictException.cannotCancel(uuid(42), OrderStatus.PENDING);
        when(service.cancelOrder(CUSTOMER, uuid(42))).thenThrow(conflict);

        assertSame(conflict, assertThrows(OrderConflictException.class,
                () -> controller.cancelOrder(TOKEN, uuid(42))));
    }

    // getOrderById tests

    @Test void getOrderByIdReturnsServiceOrder() {
        Order order = savedOrder(uuid(42));
        when(service.getOrderById(CUSTOMER, uuid(42))).thenReturn(order);

        assertDescribes(order, controller.getOrderById(TOKEN, uuid(42)));
    }

    @Test void getOrderByIdPropagatesNotFound() {
        OrderNotFoundException failure = new OrderNotFoundException(uuid(42));
        when(service.getOrderById(CUSTOMER, uuid(42))).thenThrow(failure);
        assertSame(failure, assertThrows(OrderNotFoundException.class,
                () -> controller.getOrderById(TOKEN, uuid(42))));
    }

    // listOrders tests

    @Test void listOrdersWithoutStatusReturnsServiceOrders() {
        when(service.listOrders(CUSTOMER, null)).thenReturn(List.of(savedOrder(uuid(1)), savedOrder(uuid(2))));

        List<OrderDTO> responses = controller.listOrders(TOKEN, null);

        assertEquals(List.of(uuid(1), uuid(2)), responses.stream().map(OrderDTO::id).toList());
    }

    @Test void listOrdersPassesStatusToService() {
        Order order = savedOrder(uuid(1));
        when(service.listOrders(CUSTOMER, OrderStatus.PENDING)).thenReturn(List.of(order));

        List<OrderDTO> responses = controller.listOrders(TOKEN, OrderStatus.PENDING);

        assertEquals(1, responses.size());
        assertDescribes(order, responses.get(0));
    }

    @Test void listOrdersReturnsEmptyList() {
        when(service.listOrders(CUSTOMER, OrderStatus.CANCELLED)).thenReturn(List.of());

        assertEquals(List.of(), controller.listOrders(TOKEN, OrderStatus.CANCELLED));
    }
}
