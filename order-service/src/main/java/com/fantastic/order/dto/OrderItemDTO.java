package com.fantastic.order.dto;

import com.fantastic.order.entity.OrderItem;

/**
 * One priced line of an order returned to API clients.
 */
public record OrderItemDTO(
        Long productId,

        Integer quantity,

        long unitPriceCents) {

    public static OrderItemDTO from(OrderItem item) {
        return new OrderItemDTO(
                item.getProductId(), item.getQuantity(), item.getUnitPriceCents());
    }
}
