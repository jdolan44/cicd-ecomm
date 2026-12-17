package com.fantastic.order;

import com.fantastic.order.client.InventoryClient;
import com.fantastic.order.client.UserClient;
import com.fantastic.order.entity.KnownUser;
import com.fantastic.order.entity.KnownUserStatus;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderEvent;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.entity.ProcessedEvent;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderConflictException;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.exception.OrderValidationException;
import com.fantastic.order.messaging.factory.OrderEventFactory;
import com.fantastic.order.repository.KnownUserRepository;
import com.fantastic.order.repository.OrderEventRepository;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import com.fantastic.order.service.Customer;
import com.fantastic.order.service.OrderLine;
import com.fantastic.order.service.KnownUserService;
import com.fantastic.order.service.OrderService;
import io.grpc.Status;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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

import static com.fantastic.order.TestTokens.ALICE;
import static com.fantastic.order.TestTokens.BOB;
import static com.fantastic.order.TestTokens.ISSUER;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {
    static final Customer CUSTOMER = TestTokens.customerOf(ALICE);
    /** A valid token whose identity no UserRegistered has brought. */
    static final Customer STRANGER = TestTokens.customerOf(BOB);

    @Mock OrderRepository repository;
    @Mock KnownUserRepository knownUsers;
    @Mock InventoryClient inventory;
    @Mock OrderEventFactory eventFactory;
    @Mock OrderEventRepository eventRepository;
    @Mock ProcessedEventRepository processedEvents;
    @Mock UserClient userService;
    /** The real thing, over the mocked known_users: the customer lookup is part of what is tested. */
    KnownUserService users;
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
        users = new KnownUserService(knownUsers, processedEvents, userService);
        service = new OrderService(repository, eventFactory, eventRepository, processedEvents,
                users, inventory, transactions, new SimpleMeterRegistry());
    }

    /** CUSTOMER is user 7. */
    private void customerIsUser7(KnownUserStatus status) {
        when(knownUsers.findByIssuerAndSubject(ISSUER, ALICE))
                .thenReturn(Optional.of(new KnownUser(7L, ISSUER, ALICE, status)));
    }

    private void customerIsUser7() {
        customerIsUser7(KnownUserStatus.ACTIVE);
    }

    private void strangerIsUnknown() {
        when(knownUsers.findByIssuerAndSubject(ISSUER, BOB)).thenReturn(Optional.empty());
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
        customerIsUser7();
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(inventory.currentUnitPriceCents(102L)).thenReturn(250L);
        when(repository.save(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        Order result = service.placeOrder(CUSTOMER, List.of(new OrderLine(101L, 2), new OrderLine(102L, 1)));

        InOrder calls = inOrder(knownUsers, inventory, repository, eventFactory, eventRepository);
        calls.verify(knownUsers).findByIssuerAndSubject(ISSUER, ALICE);
        calls.verify(inventory).currentUnitPriceCents(101L);
        calls.verify(inventory).currentUnitPriceCents(102L);
        calls.verify(repository).save(any(Order.class));
        calls.verify(eventFactory).createOrderPlaced(result);
        calls.verify(eventRepository).save(any());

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
        when(eventRepository.save(any())).thenAnswer(call -> {
            assertTrue(transactions.open, "OrderPlaced written outside the transaction");
            return call.getArgument(0);
        });
        when(knownUsers.findByIssuerAndSubject(ISSUER, ALICE)).thenAnswer(call -> {
            assertFalse(transactions.open, "user checked inside the order transaction");
            return Optional.of(new KnownUser(7L, ISSUER, ALICE, KnownUserStatus.ACTIVE));
        });

        service.placeOrder(CUSTOMER, List.of(new OrderLine(101L, 2)));

        assertEquals(1, transactions.started);
        verify(eventRepository).save(any());
    }

    @Test void placeOrderWritesOrderPlacedForTheSavedOrder() {
        customerIsUser7();
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        Order stored = order();
        when(repository.save(any(Order.class))).thenReturn(stored);
        OrderEvent placed = new OrderEvent("order-events", "key", "{}");
        when(eventFactory.createOrderPlaced(stored)).thenReturn(placed);

        service.placeOrder(CUSTOMER, List.of(new OrderLine(101L, 2)));

        verify(eventFactory).createOrderPlaced(stored);
        verify(eventRepository).save(placed);
        verifyNoMoreInteractions(eventFactory, eventRepository);
    }

    @Test void placeOrderReturnsWhatTheRepositorySaved() {
        customerIsUser7();
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        Order stored = order();
        when(repository.save(any(Order.class))).thenReturn(stored);

        assertSame(stored, service.placeOrder(CUSTOMER, List.of(new OrderLine(101L, 2))));
    }

    @Test void aProductOnSeveralLinesIsLookedUpOnce() {
        customerIsUser7();
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(repository.save(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        service.placeOrder(CUSTOMER, List.of(new OrderLine(101L, 2), new OrderLine(101L, 1)));

        verify(inventory, times(1)).currentUnitPriceCents(101L);
        Order saved = savedOrder();
        assertEquals(2, saved.getItems().size());
        assertEquals(4500L, saved.getTotalCents());
    }

    @Test void aCustomerUnknownHereAndToUserServiceCannotOrder() {
        strangerIsUnknown();
        when(userService.findByIdentity(ISSUER, BOB)).thenReturn(Optional.empty());

        OrderRejectedException failure = assertThrows(OrderRejectedException.class,
                () -> service.placeOrder(STRANGER, List.of(new OrderLine(101L, 1))));

        assertEquals(OrderRejectedException.Reason.USER_NOT_FOUND, failure.getReason());
        verifyNoInteractions(inventory, repository, eventFactory, eventRepository);
        assertEquals(0, transactions.started);
    }

    @Test void aCustomerNotYetInKnownUsersButActiveInUserServiceCanOrder() {
        strangerIsUnknown();
        when(userService.findByIdentity(ISSUER, BOB)).thenReturn(Optional.of(new UserClient.RemoteUser(8L, true)));
        when(knownUsers.findById(8L)).thenReturn(Optional.empty());
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(repository.save(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        Order placed = service.placeOrder(STRANGER, List.of(new OrderLine(101L, 1)));

        assertEquals(8L, placed.getUserId());
        verify(knownUsers).save(argThat((KnownUser user) -> user.getUserId() == 8L && BOB.equals(user.getSubject())));
    }

    @Test void userServiceBeingDownStopsAnUnknownCustomerBeforeInventory() {
        strangerIsUnknown();
        when(userService.findByIdentity(ISSUER, BOB)).thenThrow(
                new DependencyUnavailableException("user-service", Status.UNAVAILABLE, new RuntimeException()));

        assertThrows(DependencyUnavailableException.class,
                () -> service.placeOrder(STRANGER, List.of(new OrderLine(101L, 1))));

        verifyNoInteractions(inventory, repository, eventFactory, eventRepository);
        assertEquals(0, transactions.started);
    }

    @Test void aDeactivatedUserStopsBeforeInventoryAndSavesNothing() {
        customerIsUser7(KnownUserStatus.DEACTIVATED);

        OrderRejectedException failure = assertThrows(OrderRejectedException.class,
                () -> service.placeOrder(CUSTOMER, List.of(new OrderLine(101L, 1))));

        assertEquals(OrderRejectedException.Reason.USER_DEACTIVATED, failure.getReason());
        assertEquals("User 7 is not active", failure.getMessage());
        verifyNoInteractions(inventory, repository, eventFactory, eventRepository);
        assertEquals(0, transactions.started);
    }

    @Test void rejectedProductSavesNothing() {
        customerIsUser7();
        when(inventory.currentUnitPriceCents(101L)).thenReturn(1500L);
        when(inventory.currentUnitPriceCents(102L)).thenThrow(OrderRejectedException.productDiscontinued(102L));

        assertThrows(OrderRejectedException.class, () -> service.placeOrder(
                CUSTOMER, List.of(new OrderLine(101L, 1), new OrderLine(102L, 1))));

        verify(repository, never()).save(any());
        verifyNoInteractions(eventFactory, eventRepository);
    }

    @Test void unavailableDependencySavesNothing() {
        customerIsUser7();
        DependencyUnavailableException unavailable =
                new DependencyUnavailableException("inventory-service", Status.DEADLINE_EXCEEDED, null);
        when(inventory.currentUnitPriceCents(101L)).thenThrow(unavailable);

        assertSame(unavailable, assertThrows(DependencyUnavailableException.class,
                () -> service.placeOrder(CUSTOMER, List.of(new OrderLine(101L, 1)))));

        verify(repository, never()).save(any());
        verifyNoInteractions(eventFactory, eventRepository);
    }

    @Test void placeOrderRejectsTotalThatOverflows() {
        customerIsUser7();
        when(inventory.currentUnitPriceCents(101L)).thenReturn(Long.MAX_VALUE);

        OrderValidationException failure = assertThrows(OrderValidationException.class,
                () -> service.placeOrder(CUSTOMER, List.of(new OrderLine(101L, 2))));

        assertEquals("Order total is too large", failure.getMessage());
        verify(repository, never()).save(any());
    }

    // cancelOrder tests

    @Test void cancellingAConfirmedOrderCancelsItAndWritesOrderCancelled() {
        customerIsUser7();
        Order order = confirmedOrder(uuid(42));
        when(repository.findWithItemsByIdAndUserId(uuid(42), 7L)).thenReturn(Optional.of(order));
        when(repository.save(order)).thenReturn(order);

        Order result = service.cancelOrder(CUSTOMER, uuid(42));

        assertSame(order, result);
        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        InOrder calls = inOrder(repository, eventFactory, eventRepository);
        calls.verify(repository).save(order);
        calls.verify(eventFactory).createOrderCancelled(order);
        calls.verify(eventRepository).save(any());
    }

    @Test void cancellingACancelledOrderAgainWritesNoSecondEvent() {
        customerIsUser7();
        Order order = confirmedOrder(uuid(42));
        order.cancel();
        when(repository.findWithItemsByIdAndUserId(uuid(42), 7L)).thenReturn(Optional.of(order));

        assertSame(order, service.cancelOrder(CUSTOMER, uuid(42)));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventFactory, eventRepository);
    }

    @Test void aPendingOrderCannotBeCancelled() {
        customerIsUser7();
        Order order = order();
        ReflectionTestUtils.setField(order, "id", uuid(42));
        when(repository.findWithItemsByIdAndUserId(uuid(42), 7L)).thenReturn(Optional.of(order));

        OrderConflictException failure =
                assertThrows(OrderConflictException.class, () -> service.cancelOrder(CUSTOMER, uuid(42)));

        assertEquals(OrderStatus.PENDING, failure.getStatus());
        assertEquals("Order " + uuid(42) + " is PENDING; only a CONFIRMED order can be cancelled",
                failure.getMessage());
        assertEquals(OrderStatus.PENDING, order.getStatus());
        verify(repository, never()).save(any());
        verifyNoInteractions(eventFactory, eventRepository);
    }

    @Test void aRejectedOrderCannotBeCancelled() {
        customerIsUser7();
        Order order = order();
        order.reject("OUT_OF_STOCK");
        when(repository.findWithItemsByIdAndUserId(uuid(42), 7L)).thenReturn(Optional.of(order));

        OrderConflictException failure =
                assertThrows(OrderConflictException.class, () -> service.cancelOrder(CUSTOMER, uuid(42)));

        assertEquals(OrderStatus.REJECTED, failure.getStatus());
        verifyNoInteractions(eventFactory, eventRepository);
    }

    @Test void cancellingAnOrderTheCustomerDoesNotOwnThrowsNotFound() {
        customerIsUser7();
        // Another user's order, or none at all: the query is by ID and owner, so both look the same.
        when(repository.findWithItemsByIdAndUserId(uuid(42), 7L)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class, () -> service.cancelOrder(CUSTOMER, uuid(42)));

        verify(repository, never()).save(any());
        verifyNoInteractions(eventFactory, eventRepository);
    }

    @Test void aCustomerWhoIsNotAKnownUserCannotCancelAnything() {
        strangerIsUnknown();

        assertThrows(OrderNotFoundException.class, () -> service.cancelOrder(STRANGER, uuid(42)));

        verifyNoInteractions(repository, eventFactory, eventRepository);
    }

    // getOrderById tests

    @Test void getOrderByIdReturnsTheCustomersOrder() {
        customerIsUser7();
        Order order = order();
        when(repository.findWithItemsByIdAndUserId(uuid(42), 7L)).thenReturn(Optional.of(order));

        assertSame(order, service.getOrderById(CUSTOMER, uuid(42)));
    }

    @Test void getOrderByIdThrowsWhenTheCustomerHasNoSuchOrder() {
        customerIsUser7();
        when(repository.findWithItemsByIdAndUserId(uuid(42), 7L)).thenReturn(Optional.empty());

        OrderNotFoundException failure =
                assertThrows(OrderNotFoundException.class, () -> service.getOrderById(CUSTOMER, uuid(42)));

        assertEquals("Order not found with id: " + uuid(42), failure.getMessage());
    }

    @Test void getOrderByIdForACustomerWhoIsNotAKnownUserThrowsNotFound() {
        strangerIsUnknown();

        assertThrows(OrderNotFoundException.class, () -> service.getOrderById(STRANGER, uuid(42)));

        verifyNoInteractions(repository);
    }

    // listOrders tests

    @Test void listOrdersWithoutStatusReturnsTheCustomersOrders() {
        customerIsUser7();
        List<Order> orders = List.of(order(), order());
        when(repository.findByUserIdOrderByCreatedAtAsc(7L)).thenReturn(orders);

        assertSame(orders, service.listOrders(CUSTOMER, null));
        verify(repository, never()).findByUserIdAndStatusOrderByCreatedAtAsc(anyLong(), any());
    }

    @Test void listOrdersWithStatusFilters() {
        customerIsUser7();
        List<Order> orders = List.of(order());
        when(repository.findByUserIdAndStatusOrderByCreatedAtAsc(7L, OrderStatus.PENDING)).thenReturn(orders);

        assertSame(orders, service.listOrders(CUSTOMER, OrderStatus.PENDING));
        verify(repository, never()).findByUserIdOrderByCreatedAtAsc(anyLong());
    }

    @Test void listOrdersReturnsEmptyList() {
        customerIsUser7();
        when(repository.findByUserIdAndStatusOrderByCreatedAtAsc(7L, OrderStatus.CANCELLED)).thenReturn(List.of());

        assertEquals(List.of(), service.listOrders(CUSTOMER, OrderStatus.CANCELLED));
    }

    @Test void aCustomerWhoIsNotAKnownUserHasNoOrders() {
        strangerIsUnknown();

        assertEquals(List.of(), service.listOrders(STRANGER, null));
        verifyNoInteractions(repository);
    }

    // inventory outcome tests (InventoryReserved, InventoryReservationFailed, InventoryReleased)

    static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    private Order pendingOrderExists() {
        Order order = order();
        ReflectionTestUtils.setField(order, "id", uuid(42));
        when(repository.findById(uuid(42))).thenReturn(Optional.of(order));
        return order;
    }

    private ProcessedEvent recordedEvent() {
        ArgumentCaptor<ProcessedEvent> saved = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processedEvents).save(saved.capture());
        return saved.getValue();
    }

    @Test void confirmOrderConfirmsAPendingOrderAndRecordsTheEvent() {
        Order order = pendingOrderExists();

        service.confirmOrder(EVENT_ID, uuid(42));

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertEquals(EVENT_ID, recordedEvent().getEventId());
        assertEquals("InventoryReserved", recordedEvent().getEventType());
    }

    @Test void rejectOrderRejectsAPendingOrderWithTheReason() {
        Order order = pendingOrderExists();

        service.rejectOrder(EVENT_ID, uuid(42), "OUT_OF_STOCK");

        assertEquals(OrderStatus.REJECTED, order.getStatus());
        assertEquals("OUT_OF_STOCK", order.getRejectionReason());
        assertEquals(EVENT_ID, recordedEvent().getEventId());
        assertEquals("InventoryReservationFailed", recordedEvent().getEventType());
    }

    @Test void aRedeliveredInventoryEventChangesNothing() {
        Order order = order();
        when(processedEvents.existsById(EVENT_ID)).thenReturn(true);

        service.rejectOrder(EVENT_ID, uuid(42), "OUT_OF_STOCK");

        assertEquals(OrderStatus.PENDING, order.getStatus());
        verifyNoInteractions(repository);
        verify(processedEvents, never()).save(any());
    }

    @Test void aSecondOutcomeForTheSameOrderDoesNotUndoTheFirst() {
        Order order = pendingOrderExists();
        order.confirm();

        service.rejectOrder(EVENT_ID, uuid(42), "OUT_OF_STOCK");

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertNull(order.getRejectionReason());
        assertEquals(EVENT_ID, recordedEvent().getEventId());
    }

    @Test void confirmingACancelledOrderLeavesItCancelled() {
        Order order = pendingOrderExists();
        order.confirm();
        order.cancel();

        service.confirmOrder(EVENT_ID, uuid(42));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
    }

    @Test void inventoryReleasedIsRecordedAndLeavesTheOrderCancelled() {
        Order order = pendingOrderExists();
        order.confirm();
        order.cancel();

        service.recordInventoryReleased(EVENT_ID, uuid(42));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals("InventoryReleased", recordedEvent().getEventType());
    }

    @Test void anInventoryEventForAnUnknownOrderIsRecordedSoItIsNotRetried() {
        when(repository.findById(uuid(42))).thenReturn(Optional.empty());

        service.confirmOrder(EVENT_ID, uuid(42));

        assertEquals(EVENT_ID, recordedEvent().getEventId());
    }

    @Test void inventoryOutcomesNeverWriteAnOrderEvent() {
        pendingOrderExists();

        service.confirmOrder(EVENT_ID, uuid(42));

        verifyNoInteractions(eventFactory, eventRepository);
    }
}
