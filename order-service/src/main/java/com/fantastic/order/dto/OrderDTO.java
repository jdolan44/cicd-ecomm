package com.fantastic.order.dto;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderValidationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An order as sent by and returned to API clients.
 *
 * <p>When placing an order only {@code userId} and {@code items} are read.
 * The service decides {@code id}, {@code status}, {@code totalCents},
 * {@code createdAt} and {@code updatedAt}; values a client sends for them are
 * ignored, and they are always filled in on the way out.
 */
public record OrderDTO(
        UUID id,

        @NotNull(message = "User ID is required")
        UUID userId,

        OrderStatus status,

        Long totalCents,

        Instant createdAt,

        Instant updatedAt,

        @NotEmpty(message = "An order needs at least one item")
        List<@NotNull(message = "Item cannot be null") @Valid OrderItemDTO> items) {

    public static OrderDTO from(Order order) {
        return new OrderDTO(
                order.getId(),
                order.getUserId(),
                order.getStatus(),
                order.getTotalCents(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                order.getItems().stream().map(OrderItemDTO::from).toList());
    }

    /**
     * Builds the new PENDING order this DTO asks for, with its items in the
     * order given and its total worked out.
     *
     * @throws OrderValidationException if the total does not fit in a long
     */
    public Order toOrder() {
        Order order = new Order(userId);
        try {
            for (OrderItemDTO item : items) {
                order.addItem(item.productId(), item.quantity(), item.unitPriceCents());
            }
        } catch (ArithmeticException overflow) {
            throw new OrderValidationException("Order total is too large");
        }
        return order;
    }
}
