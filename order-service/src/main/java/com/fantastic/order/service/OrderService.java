package com.fantastic.order.service;

import com.fantastic.order.client.InventoryClient;
import com.fantastic.order.client.UserClient;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderConflictException;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderValidationException;
import com.fantastic.order.messaging.OrderOutbox;
import com.fantastic.order.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orders and their life cycle. Events go to the outbox (OrderOutbox) in the
 * same transaction as the order change; nothing on the request path talks to
 * Kafka.
 */
@Service
public class OrderService {

    private final OrderRepository repository;
    private final UserClient users;
    private final InventoryClient inventory;
    private final OrderOutbox outbox;
    private final TransactionOperations transactions;

    public OrderService(OrderRepository repository, UserClient users, InventoryClient inventory,
                        OrderOutbox outbox, TransactionOperations transactions) {
        this.repository = repository;
        this.users = users;
        this.inventory = inventory;
        this.outbox = outbox;
        this.transactions = transactions;
    }

    /**
     * Checks the user and products over gRPC, then saves a PENDING order with
     * prices copied from inventory and writes OrderPlaced to the outbox, in
     * one transaction. The gRPC calls run before that transaction, so no
     * database connection is held while waiting for them.
     */
    public Order placeOrder(long userId, List<OrderLine> lines) {
        users.requireActiveUser(userId);

        Map<Long, Long> unitPrices = new HashMap<>();   //maps, my beloved
        Order order = new Order(userId);
        for (OrderLine line : lines) {
            long unitPriceCents = getOrFetchUnitPriceCents(line.productId(), unitPrices);
            try {
                order.addItem(line.productId(), line.quantity(), unitPriceCents);
            } catch (ArithmeticException overflow) {
                throw new OrderValidationException("Order total is too large");
            }
        }
        return transactions.execute(status -> {
            Order saved = repository.save(order);
            outbox.orderPlaced(saved);
            return saved;
        });
    }

    private long getOrFetchUnitPriceCents(long productId, Map<Long, Long> unitPrices) {
        if (unitPrices.containsKey(productId)) {
            return unitPrices.get(productId);
        }

        long unitPriceCents = inventory.currentUnitPriceCents(productId);
        unitPrices.put(productId, unitPriceCents);
        return unitPriceCents;
    }

    /**
     * Cancels a CONFIRMED order and writes OrderCancelled to the outbox, in one
     * transaction; inventory-service then releases the reservation. Cancelling
     * an order that is already CANCELLED changes nothing and writes no second
     * event, so a client may safely retry.
     *
     * @throws OrderNotFoundException if there is no such order
     * @throws OrderConflictException if the order is PENDING or REJECTED
     */
    @Transactional
    public Order cancelOrder(UUID id) {
        Order order = repository.findWithItemsById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return order;
        }
        if (order.getStatus() != OrderStatus.CONFIRMED) {
            throw OrderConflictException.cannotCancel(id, order.getStatus());
        }
        order.cancel();
        Order saved = repository.save(order);
        outbox.orderCancelled(saved);
        return saved;
    }

    @Transactional(readOnly = true)
    public Order getOrderById(UUID id) {
        return repository.findWithItemsById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Order> listOrders(OrderStatus status) {
        if (status == null) {
            return repository.findAllByOrderByCreatedAtAsc();
        }
        return repository.findByStatusOrderByCreatedAtAsc(status);
    }
}
