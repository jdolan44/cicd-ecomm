package com.fantastic.order.repository;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    // The entity graphs load the items in the same query as the orders.

    @EntityGraph(attributePaths = "items")
    Optional<Order> findWithItemsById(UUID id);

    @EntityGraph(attributePaths = "items")
    List<Order> findAllByOrderByCreatedAtAsc();

    @EntityGraph(attributePaths = "items")
    List<Order> findByStatusOrderByCreatedAtAsc(OrderStatus status);
}
