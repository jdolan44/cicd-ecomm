package com.fantastic.order;

import com.fantastic.order.client.InventoryClient;
import com.fantastic.order.client.UserClient;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.exception.OrderValidationException;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.service.OrderLine;
import com.fantastic.order.service.OrderService;
import io.grpc.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {
    @Mock OrderRepository repository;
    @Mock UserClient users;
    @Mock InventoryClient inventory;
    @InjectMocks OrderService service;

    /** Readable fixed IDs: uuid(42) is 00000000-0000-0000-0000-000000000042. */
    private static UUID uuid(int n) {
        return UUID.fromString(String.format("00000000-0000-0000-0000-%012d", n));
    }

    private static Order order() {
        Order order = new Order(7L);
        order.addItem(101L, 2, 1500L);
        return order;
    }

    private Order savedOrder() {
        ArgumentCaptor<Order> saved = ArgumentCaptor.forClass(Order.class);
        verify(repository).save(saved.capture());
        return saved.getValue();
    }

    // placeOrder tests

    @Test void placeOrderChecksTheUserThenCopiesPricesAndSaves() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(inventory.currentUnitPriceCents(102L)).thenReturn(250L);
        when(repository.save(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        Order result = service.placeOrder(7L, List.of(new OrderLine(101L, 2), new OrderLine(102L, 1)));

        InOrder calls = inOrder(users, inventory, repository);
        calls.verify(users).requireActiveUser(7L);
        calls.verify(inventory).currentUnitPriceCents(101L);
        calls.verify(inventory).currentUnitPriceCents(102L);
        calls.verify(repository).save(any(Order.class));

        Order saved = savedOrder();
        assertSame(saved, result);
        assertEquals(7L, saved.getUserId());
        assertEquals(OrderStatus.PENDING, saved.getStatus());
        assertEquals(3250L, saved.getTotalCents());
        assertEquals(101L, saved.getItems().get(0).getProductId());
        assertEquals(2, saved.getItems().get(0).getQuantity());
        assertEquals(1500L, saved.getItems().get(0).getUnitPriceCents());
        assertEquals(102L, saved.getItems().get(1).getProductId());
        assertEquals(250L, saved.getItems().get(1).getUnitPriceCents());
    }

    @Test void placeOrderReturnsWhatTheRepositorySaved() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        Order stored = order();
        when(repository.save(any(Order.class))).thenReturn(stored);

        assertSame(stored, service.placeOrder(7L, List.of(new OrderLine(101L, 2))));
    }

    @Test void aProductOnSeveralLinesIsLookedUpOnce() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(repository.save(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        service.placeOrder(7L, List.of(new OrderLine(101L, 2), new OrderLine(101L, 1)));

        verify(inventory, times(1)).currentUnitPriceCents(101L);
        Order saved = savedOrder();
        assertEquals(2, saved.getItems().size());
        assertEquals(4500L, saved.getTotalCents());
    }

    @Test void rejectedUserStopsBeforeInventoryAndSavesNothing() {
        OrderRejectedException rejection = OrderRejectedException.userDeactivated(7L);
        doThrow(rejection).when(users).requireActiveUser(7L);

        assertSame(rejection, assertThrows(OrderRejectedException.class,
                () -> service.placeOrder(7L, List.of(new OrderLine(101L, 1)))));

        verifyNoInteractions(inventory, repository);
    }

    @Test void rejectedProductSavesNothing() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(inventory.currentUnitPriceCents(102L)).thenThrow(OrderRejectedException.productDiscontinued(102L));

        assertThrows(OrderRejectedException.class, () -> service.placeOrder(
                7L, List.of(new OrderLine(101L, 1), new OrderLine(102L, 1))));

        verify(repository, never()).save(any());
    }

    @Test void unavailableDependencySavesNothing() {
        DependencyUnavailableException unavailable =
                new DependencyUnavailableException("inventory-service", Status.DEADLINE_EXCEEDED, null);
        when(inventory.currentUnitPriceCents(101L)).thenThrow(unavailable);

        assertSame(unavailable, assertThrows(DependencyUnavailableException.class,
                () -> service.placeOrder(7L, List.of(new OrderLine(101L, 1)))));

        verify(repository, never()).save(any());
    }

    @Test void placeOrderRejectsTotalThatOverflows() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(Long.MAX_VALUE);

        OrderValidationException failure = assertThrows(OrderValidationException.class,
                () -> service.placeOrder(7L, List.of(new OrderLine(101L, 2))));

        assertEquals("Order total is too large", failure.getMessage());
        verify(repository, never()).save(any());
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
