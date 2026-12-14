package com.fantastic.order.dto;

import com.fantastic.order.service.OrderLine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * The body of POST /api/v1/orders: only the items. Prices come from inventory,
 * and the order is always placed for the user the access token belongs to; a
 * userId in the body is ignored, like any other unknown field.
 */
public record OrderRequest(
        @NotEmpty(message = "An order needs at least one item")
        List<@NotNull(message = "Item cannot be null") @Valid OrderItemRequest> items) {

    public List<OrderLine> toOrderLines() {
        return items.stream()
                .map(item -> new OrderLine(item.productId(), item.quantity()))
                .toList();
    }
}
