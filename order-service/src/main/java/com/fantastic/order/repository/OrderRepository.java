package com.fantastic.order.repository;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    // The entity graphs load the items in the same query as the orders. The
    // user ID is part of every customer-facing query, so another customer's
    // order is simply not found.

    @EntityGraph(attributePaths = "items")
    Optional<Order> findWithItemsByIdAndUserId(UUID id, long userId);

    @EntityGraph(attributePaths = "items")
    List<Order> findByUserIdOrderByCreatedAtAsc(long userId);

    @EntityGraph(attributePaths = "items")
    List<Order> findByUserIdAndStatusOrderByCreatedAtAsc(long userId, OrderStatus status);
}
