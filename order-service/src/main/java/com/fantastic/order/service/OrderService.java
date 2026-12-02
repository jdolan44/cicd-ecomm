package com.fantastic.order.service;

import com.fantastic.order.client.InventoryClient;
import com.fantastic.order.client.UserClient;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderValidationException;
import com.fantastic.order.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository repository;
    private final UserClient users;
    private final InventoryClient inventory;

    public OrderService(OrderRepository repository, UserClient users, InventoryClient inventory) {
        this.repository = repository;
        this.users = users;
        this.inventory = inventory;
    }

    /** Creates and saves an order using prices fetched from inventory. */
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
        return repository.save(order);
    }

    private long getOrFetchUnitPriceCents(long productId, Map<Long, Long> unitPrices) {
        if (unitPrices.containsKey(productId)) {
            return unitPrices.get(productId);
        }

        long unitPriceCents = inventory.currentUnitPriceCents(productId);
        unitPrices.put(productId, unitPriceCents);
        return unitPriceCents;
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
