package com.fantastic.order;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The status transitions an order allows: only forward from PENDING, and cancel from CONFIRMED. */
class OrderLifecycleTest {

    private static Order pending() {
        Order order = new Order(7L);
        order.addItem(101L, 1, 1500L);
        return order;
    }

    @Test void pendingCanBeConfirmed() {
        Order order = pending();

        assertTrue(order.confirm());
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertNull(order.getRejectionReason());
        assertFalse(order.getUpdatedAt().isBefore(order.getCreatedAt()));
    }

    @Test void pendingCanBeRejectedWithAReason() {
        Order order = pending();

        assertTrue(order.reject("OUT_OF_STOCK"));
        assertEquals(OrderStatus.REJECTED, order.getStatus());
        assertEquals("OUT_OF_STOCK", order.getRejectionReason());
    }

    @Test void confirmingTwiceChangesNothingTheSecondTime() {
        Order order = pending();
        order.confirm();

        assertFalse(order.confirm());
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
    }

    @Test void aConfirmedOrderCannotBeRejected() {
        Order order = pending();
        order.confirm();

        assertFalse(order.reject("OUT_OF_STOCK"));
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertNull(order.getRejectionReason());
    }

    @Test void aRejectedOrderCannotBeConfirmed() {
        Order order = pending();
        order.reject("OUT_OF_STOCK");

        assertFalse(order.confirm());
        assertEquals(OrderStatus.REJECTED, order.getStatus());
    }

    @Test void aConfirmedOrderCanBeCancelled() {
        Order order = pending();
        order.confirm();

        order.cancel();

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertFalse(order.confirm());
    }

    @Test void onlyAConfirmedOrderCanBeCancelled() {
        Order order = pending();
        assertThrows(IllegalStateException.class, order::cancel);
        assertEquals(OrderStatus.PENDING, order.getStatus());

        order.reject("OUT_OF_STOCK");
        assertThrows(IllegalStateException.class, order::cancel);

        Order cancelled = pending();
        cancelled.confirm();
        cancelled.cancel();
        assertThrows(IllegalStateException.class, cancelled::cancel);
    }
}
