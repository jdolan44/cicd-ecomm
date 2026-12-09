package com.fantastic.order;

import com.fantastic.order.client.InventoryClient;
import com.fantastic.order.client.UserClient;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderConflictException;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.exception.OrderValidationException;
import com.fantastic.order.messaging.OrderOutbox;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.service.OrderLine;
import com.fantastic.order.service.OrderService;
import io.grpc.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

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
    @Mock OrderOutbox outbox;
    OrderService service;

    /** Runs the callback without a database, counting transactions and noting whether one is open. */
    static class RecordingTransactions implements TransactionOperations {
        int started;
        boolean open;

        @Override
        public <T> T execute(TransactionCallback<T> action) {
            started++;
            open = true;
            try {
                return action.doInTransaction(null);
            } finally {
                open = false;
            }
        }
    }

    final RecordingTransactions transactions = new RecordingTransactions();

    @BeforeEach
    void createService() {
        service = new OrderService(repository, users, inventory, outbox, transactions);
    }

    /** Readable fixed IDs: uuid(42) is 00000000-0000-0000-0000-000000000042. */
    private static UUID uuid(int n) {
        return UUID.fromString(String.format("00000000-0000-0000-0000-%012d", n));
    }

    private static Order order() {
        Order order = new Order(7L);
        order.addItem(101L, 2, 1500L);
        return order;
    }

    private static Order confirmedOrder(UUID id) {
        Order order = order();
        ReflectionTestUtils.setField(order, "id", id);
        order.confirm();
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

        InOrder calls = inOrder(users, inventory, repository, outbox);
        calls.verify(users).requireActiveUser(7L);
        calls.verify(inventory).currentUnitPriceCents(101L);
        calls.verify(inventory).currentUnitPriceCents(102L);
        calls.verify(repository).save(any(Order.class));
        calls.verify(outbox).orderPlaced(result);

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

    @Test void placeOrderSavesTheOrderAndItsEventInOneTransaction() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(repository.save(any(Order.class))).thenAnswer(call -> {
            assertTrue(transactions.open, "order saved outside the transaction");
            return call.getArgument(0);
        });
        when(outbox.orderPlaced(any(Order.class))).thenAnswer(call -> {
            assertTrue(transactions.open, "OrderPlaced written outside the transaction");
            return null;
        });
        doAnswer(call -> {
            assertFalse(transactions.open, "user-service called inside the transaction");
            return null;
        }).when(users).requireActiveUser(7L);

        service.placeOrder(7L, List.of(new OrderLine(101L, 2)));

        assertEquals(1, transactions.started);
        verify(outbox).orderPlaced(any(Order.class));
    }

    @Test void placeOrderWritesOrderPlacedForTheSavedOrder() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        Order stored = order();
        when(repository.save(any(Order.class))).thenReturn(stored);

        service.placeOrder(7L, List.of(new OrderLine(101L, 2)));

        verify(outbox).orderPlaced(stored);
        verifyNoMoreInteractions(outbox);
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

        verifyNoInteractions(inventory, repository, outbox);
        assertEquals(0, transactions.started);
    }

    @Test void rejectedProductSavesNothing() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(inventory.currentUnitPriceCents(102L)).thenThrow(OrderRejectedException.productDiscontinued(102L));

        assertThrows(OrderRejectedException.class, () -> service.placeOrder(
                7L, List.of(new OrderLine(101L, 1), new OrderLine(102L, 1))));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void unavailableDependencySavesNothing() {
        DependencyUnavailableException unavailable =
                new DependencyUnavailableException("inventory-service", Status.DEADLINE_EXCEEDED, null);
        when(inventory.currentUnitPriceCents(101L)).thenThrow(unavailable);

        assertSame(unavailable, assertThrows(DependencyUnavailableException.class,
                () -> service.placeOrder(7L, List.of(new OrderLine(101L, 1)))));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void placeOrderRejectsTotalThatOverflows() {
        when(inventory.currentUnitPriceCents(101L)).thenReturn(Long.MAX_VALUE);

        OrderValidationException failure = assertThrows(OrderValidationException.class,
                () -> service.placeOrder(7L, List.of(new OrderLine(101L, 2))));

        assertEquals("Order total is too large", failure.getMessage());
        verify(repository, never()).save(any());
    }

    // cancelOrder tests

    @Test void cancellingAConfirmedOrderCancelsItAndWritesOrderCancelled() {
        Order order = confirmedOrder(uuid(42));
        when(repository.findWithItemsById(uuid(42))).thenReturn(Optional.of(order));
        when(repository.save(order)).thenReturn(order);

        Order result = service.cancelOrder(uuid(42));

        assertSame(order, result);
        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        InOrder calls = inOrder(repository, outbox);
        calls.verify(repository).save(order);
        calls.verify(outbox).orderCancelled(order);
    }

    @Test void cancellingACancelledOrderAgainWritesNoSecondEvent() {
        Order order = confirmedOrder(uuid(42));
        order.cancel();
        when(repository.findWithItemsById(uuid(42))).thenReturn(Optional.of(order));

        assertSame(order, service.cancelOrder(uuid(42)));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void aPendingOrderCannotBeCancelled() {
        Order order = order();
        ReflectionTestUtils.setField(order, "id", uuid(42));
        when(repository.findWithItemsById(uuid(42))).thenReturn(Optional.of(order));

        OrderConflictException failure =
                assertThrows(OrderConflictException.class, () -> service.cancelOrder(uuid(42)));

        assertEquals(OrderStatus.PENDING, failure.getStatus());
        assertEquals("Order " + uuid(42) + " is PENDING; only a CONFIRMED order can be cancelled",
                failure.getMessage());
        assertEquals(OrderStatus.PENDING, order.getStatus());
        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void aRejectedOrderCannotBeCancelled() {
        Order order = order();
        order.reject("OUT_OF_STOCK");
        when(repository.findWithItemsById(uuid(42))).thenReturn(Optional.of(order));

        OrderConflictException failure =
                assertThrows(OrderConflictException.class, () -> service.cancelOrder(uuid(42)));

        assertEquals(OrderStatus.REJECTED, failure.getStatus());
        verifyNoInteractions(outbox);
    }

    @Test void cancellingAnUnknownOrderThrowsNotFound() {
        when(repository.findWithItemsById(uuid(42))).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class, () -> service.cancelOrder(uuid(42)));

        verifyNoInteractions(outbox);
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
