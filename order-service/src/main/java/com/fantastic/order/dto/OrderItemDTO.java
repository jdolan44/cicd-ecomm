package com.fantastic.order.dto;

import com.fantastic.order.entity.OrderItem;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.UUID;

/** One line of an order, as sent by and returned to API clients. */
public record OrderItemDTO(
        @NotNull(message = "Product ID is required")
        UUID productId,

        @NotNull(message = "Quantity is required")
        @Positive(message = "Quantity must be at least 1")
        Integer quantity,

        @NotNull(message = "Unit price is required")
        @PositiveOrZero(message = "Unit price cannot be negative")
        Long unitPriceCents) {

    public static OrderItemDTO from(OrderItem item) {
        return new OrderItemDTO(
                item.getProductId(), item.getQuantity(), item.getUnitPriceCents());
    }
}
