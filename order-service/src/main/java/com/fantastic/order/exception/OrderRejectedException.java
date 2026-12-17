package com.fantastic.order.exception;

/**
 * The order refers to a user or product that cannot be ordered for. Answered
 * with 422 Unprocessable Content and the {@link Reason}.
 */
public class OrderRejectedException extends RuntimeException {

    public enum Reason {
        USER_NOT_FOUND,
        USER_DEACTIVATED,
        PRODUCT_NOT_FOUND,
        PRODUCT_DISCONTINUED,
        PRODUCT_HAS_NO_PRICE
    }

    private final Reason reason;

    public OrderRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }

    public static OrderRejectedException userNotFound(long userId) {
        return new OrderRejectedException(Reason.USER_NOT_FOUND, "User " + userId + " does not exist");
    }

    /** The token is valid, but no UserRegistered has linked its issuer and subject to a user (yet). */
    public static OrderRejectedException customerNotRegistered() {
        return new OrderRejectedException(Reason.USER_NOT_FOUND, "No user is registered for this login");
    }

    public static OrderRejectedException userDeactivated(long userId) {
        return new OrderRejectedException(Reason.USER_DEACTIVATED, "User " + userId + " is not active");
    }

    public static OrderRejectedException productNotFound(long productId) {
        return new OrderRejectedException(Reason.PRODUCT_NOT_FOUND, "Product " + productId + " does not exist");
    }

    public static OrderRejectedException productDiscontinued(long productId) {
        return new OrderRejectedException(Reason.PRODUCT_DISCONTINUED, "Product " + productId + " is discontinued");
    }

    public static OrderRejectedException productHasNoPrice(long productId) {
        return new OrderRejectedException(Reason.PRODUCT_HAS_NO_PRICE, "Product " + productId + " has no price");
    }
}
