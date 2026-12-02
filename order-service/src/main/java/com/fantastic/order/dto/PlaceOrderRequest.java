package com.fantastic.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record PlaceOrderRequest(
        @NotNull(message = "User ID is required")
        @Positive(message = "User ID must be positive")
        Long userId,

        @NotEmpty(message = "An order needs at least one item")
        List<@NotNull(message = "Item cannot be null") @Valid PlaceOrderItemRequest> items) {
}
