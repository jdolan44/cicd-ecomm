package com.fantastic.order.service;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Works with Order entities only; the controller turns requests into orders
 * and orders into responses. Every order returned here has its items loaded.
 */
@Service
public class OrderService {

    private final OrderRepository repository;

    public OrderService(OrderRepository repository) {
        this.repository = repository;
    }

    /**
     * Saves a new order with its items. Nothing is checked against the user
     * or inventory services yet, and no event is published yet.
     */
    @Transactional
    public Order placeOrder(Order order) {
        return repository.save(order);
    }

    @Transactional(readOnly = true)
    public Order getOrderById(UUID id) {
        return repository.findWithItemsById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
    }

    /** All orders, or only those in the given status; oldest first. */
    @Transactional(readOnly = true)
    public List<Order> listOrders(OrderStatus status) {
        return status == null
                ? repository.findAllByOrderByCreatedAtAsc()
                : repository.findByStatusOrderByCreatedAtAsc(status);
    }
}
