package com.fantastic.order;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {
    @Mock OrderRepository repository;
    @InjectMocks OrderService service;

    /** Readable fixed IDs: uuid(42) is 00000000-0000-0000-0000-000000000042. */
    private static UUID uuid(int n) {
        return UUID.fromString(String.format("00000000-0000-0000-0000-%012d", n));
    }

    private static Order order() {
        Order order = new Order(uuid(7));
        order.addItem(uuid(101), 2, 1500L);
        return order;
    }

    // placeOrder tests

    @Test void placeOrderSavesTheOrderAndReturnsWhatWasSaved() {
        Order order = order();
        Order saved = order();
        when(repository.save(order)).thenReturn(saved);

        assertSame(saved, service.placeOrder(order));
        verify(repository).save(order);
    }

    // getOrderById tests

    @Test void getOrderByIdReturnsOrder() {
        Order order = order();
        when(repository.findWithItemsById(uuid(42))).thenReturn(Optional.of(order));

        assertSame(order, service.getOrderById(uuid(42)));
    }

    @Test void getOrderByIdThrowsWhenMissing() {
        when(repository.findWithItemsById(uuid(42))).thenReturn(Optional.empty());

        OrderNotFoundException failure =
                assertThrows(OrderNotFoundException.class, () -> service.getOrderById(uuid(42)));

        assertEquals("Order not found with id: " + uuid(42), failure.getMessage());
    }

    // listOrders tests

    @Test void listOrdersWithoutStatusReturnsAll() {
        List<Order> orders = List.of(order(), order());
        when(repository.findAllByOrderByCreatedAtAsc()).thenReturn(orders);

        assertSame(orders, service.listOrders(null));
        verify(repository, never()).findByStatusOrderByCreatedAtAsc(any());
    }

    @Test void listOrdersWithStatusFilters() {
        List<Order> orders = List.of(order());
        when(repository.findByStatusOrderByCreatedAtAsc(OrderStatus.PENDING)).thenReturn(orders);

        assertSame(orders, service.listOrders(OrderStatus.PENDING));
        verify(repository, never()).findAllByOrderByCreatedAtAsc();
    }

    @Test void listOrdersReturnsEmptyList() {
        when(repository.findByStatusOrderByCreatedAtAsc(OrderStatus.CANCELLED)).thenReturn(List.of());

        assertEquals(List.of(), service.listOrders(OrderStatus.CANCELLED));
    }
}
