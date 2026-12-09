package com.fantastic.order.dto;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An order returned to API clients.
 */
public record OrderDTO(
        UUID id,

        Long userId,

        OrderStatus status,

        Long totalCents,

        Instant createdAt,

        Instant updatedAt,

        /** Why inventory-service could not reserve the items; null unless REJECTED. */
        String rejectionReason,

        List<OrderItemDTO> items) {

    public static OrderDTO from(Order order) {
        return new OrderDTO(
                order.getId(),
                order.getUserId(),
                order.getStatus(),
                order.getTotalCents(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                order.getRejectionReason(),
                order.getItems().stream().map(OrderItemDTO::from).toList());
    }
}
