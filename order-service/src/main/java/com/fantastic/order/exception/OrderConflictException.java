package com.fantastic.order.exception;

import com.fantastic.order.entity.OrderStatus;

import java.util.UUID;

/**
 * The order is not in a state that allows the request, e.g. cancelling an
 * order that is still PENDING. Answered with 409 Conflict.
 */
public class OrderConflictException extends RuntimeException {

    private final OrderStatus status;

    public OrderConflictException(String message, OrderStatus status) {
        super(message);
        this.status = status;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public static OrderConflictException cannotCancel(UUID orderId, OrderStatus status) {
        return new OrderConflictException(
                "Order " + orderId + " is " + status + "; only a CONFIRMED order can be cancelled", status);
    }
}
