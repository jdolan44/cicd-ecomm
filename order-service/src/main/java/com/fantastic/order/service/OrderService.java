package com.fantastic.order.service;

import com.fantastic.order.client.InventoryClient;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.entity.ProcessedEvent;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderConflictException;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.exception.OrderValidationException;
import com.fantastic.order.messaging.InventoryReleased;
import com.fantastic.order.messaging.InventoryReservationFailed;
import com.fantastic.order.messaging.InventoryReserved;
import com.fantastic.order.messaging.factory.OrderEventFactory;
import com.fantastic.order.repository.OrderEventRepository;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Orders and their life cycle. Events are written to the outbox
 * (OrderEventRepository) in the same transaction as the order change; nothing
 * here talks to Kafka. Inventory-service's answers, read by
 * OrderInventoryConsumer, move orders along through confirmOrder, rejectOrder
 * and recordInventoryReleased.
 *
 * Every customer-facing method acts for a {@link Customer}, matched to a user
 * ID through known_users, and sees only that user's orders: another
 * customer's order is reported as not found, exactly like one that does not
 * exist.
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository repository;
    private final OrderEventFactory eventFactory;
    private final OrderEventRepository eventRepository;
    private final ProcessedEventRepository processedEvents;
    private final KnownUserService users;
    private final InventoryClient inventory;
    private final TransactionOperations transactions;
    private final Counter ordersPlaced;
    private final Counter ordersCancelled;

    public OrderService(OrderRepository repository, OrderEventFactory eventFactory,
                        OrderEventRepository eventRepository, ProcessedEventRepository processedEvents,
                        KnownUserService users, InventoryClient inventory, TransactionOperations transactions,
                        MeterRegistry meterRegistry) {
        this.repository = repository;
        this.eventFactory = eventFactory;
        this.eventRepository = eventRepository;
        this.processedEvents = processedEvents;
        this.users = users;
        this.inventory = inventory;
        this.transactions = transactions;
        this.ordersPlaced = Counter.builder("orders.placed")
                .description("Orders saved as PENDING and announced with OrderPlaced")
                .register(meterRegistry);
        this.ordersCancelled = Counter.builder("orders.cancelled")
                .description("CONFIRMED orders cancelled by a client")
                .register(meterRegistry);
    }

    // --------------------
    // PLACE
    // --------------------

    /**
     * Places an order for the customer: checks them against known_users (the
     * local copy kept up to date from user-events; a login not in it yet is
     * looked up in user-service over gRPC) and the products over gRPC,
     * then saves a PENDING order with prices copied from inventory and writes
     * OrderPlaced to the outbox, in one transaction. The gRPC calls run before
     * that transaction, so no database connection is held while waiting for them.
     *
     * @throws OrderRejectedException if the customer is not a registered user,
     *         is deactivated, or a product cannot be ordered
     * @throws DependencyUnavailableException if user-service (for an unknown
     *         login) or inventory-service cannot be asked
     */
    public Order placeOrder(Customer customer, List<OrderLine> lines) {
        long userId = users.requireActiveCustomer(customer);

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
        Order placed = transactions.execute(status -> {
            Order saved = repository.save(order);
            eventRepository.save(eventFactory.createOrderPlaced(saved));
            return saved;
        });
        ordersPlaced.increment();   // only once the transaction has committed
        return placed;
    }

    private long getOrFetchUnitPriceCents(long productId, Map<Long, Long> unitPrices) {
        if (unitPrices.containsKey(productId)) {
            return unitPrices.get(productId);
        }

        long unitPriceCents = inventory.currentUnitPriceCents(productId);
        unitPrices.put(productId, unitPriceCents);
        return unitPriceCents;
    }

    // --------------------
    // CANCEL
    // --------------------

    /**
     * Cancels one of the customer's CONFIRMED orders and writes OrderCancelled
     * to the outbox, in one transaction; inventory-service then releases the
     * reservation. Cancelling an order that is already CANCELLED changes
     * nothing and writes no second event, so a client may safely retry.
     *
     * @throws OrderNotFoundException if the customer has no such order
     * @throws OrderConflictException if the order is PENDING or REJECTED
     */
    @Transactional
    public Order cancelOrder(Customer customer, UUID id) {
        Order order = findOwned(customer, id);
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return order;
        }
        if (order.getStatus() != OrderStatus.CONFIRMED) {
            throw OrderConflictException.cannotCancel(id, order.getStatus());
        }
        order.cancel();
        Order saved = repository.save(order);
        eventRepository.save(eventFactory.createOrderCancelled(saved));
        ordersCancelled.increment();
        return saved;
    }

    // --------------------
    // GET BY ID / LIST
    // --------------------

    /** @throws OrderNotFoundException if the customer has no such order */
    @Transactional(readOnly = true)
    public Order getOrderById(Customer customer, UUID id) {
        return findOwned(customer, id);
    }

    /** The customer's orders, oldest first; only those in {@code status} unless it is null. */
    @Transactional(readOnly = true)
    public List<Order> listOrders(Customer customer, OrderStatus status) {
        Optional<Long> userId = users.userIdOf(customer);
        if (userId.isEmpty()) {
            return List.of();
        }
        if (status == null) {
            return repository.findByUserIdOrderByCreatedAtAsc(userId.get());
        }
        return repository.findByUserIdAndStatusOrderByCreatedAtAsc(userId.get(), status);
    }

    private Order findOwned(Customer customer, UUID id) {
        return users.userIdOf(customer)
                .flatMap(userId -> repository.findWithItemsByIdAndUserId(id, userId))
                .orElseThrow(() -> new OrderNotFoundException(id));
    }

    // ==================================================
    // INVENTORY OUTCOMES (from inventory-events)
    // ==================================================
    //
    // Idempotent: the eventId is recorded in the same transaction as the
    // status change, so a redelivered event changes nothing; and a status only
    // moves forward from PENDING, so a late or out-of-date event cannot undo
    // another.

    /** InventoryReserved: confirms a PENDING order. */
    @Transactional
    public void confirmOrder(UUID eventId, UUID orderId) {
        applyInventoryOutcome(eventId, InventoryReserved.TYPE, orderId, Order::confirm);
    }

    /** InventoryReservationFailed: rejects a PENDING order with inventory-service's reason. */
    @Transactional
    public void rejectOrder(UUID eventId, UUID orderId, String reason) {
        applyInventoryOutcome(eventId, InventoryReservationFailed.TYPE, orderId, order -> order.reject(reason));
    }

    /**
     * InventoryReleased: acknowledges a cancellation. The order was already
     * CANCELLED when OrderCancelled was written, so it is only recorded.
     */
    @Transactional
    public void recordInventoryReleased(UUID eventId, UUID orderId) {
        applyInventoryOutcome(eventId, InventoryReleased.TYPE, orderId, order -> false);
    }

    private void applyInventoryOutcome(UUID eventId, String eventType, UUID orderId, Predicate<Order> change) {
        if (processedEvents.existsById(eventId)) {
            log.info("Skipping {} {}: already handled", eventType, eventId);
            return;
        }

        Optional<Order> found = repository.findById(orderId);
        if (found.isPresent()) {
            Order order = found.get();
            if (change.test(order)) {
                log.info("Order {} is now {} ({} {})", order.getId(), order.getStatus(), eventType, eventId);
            } else {
                log.info("{} {} leaves order {} {}", eventType, eventId, order.getId(), order.getStatus());
            }
        } else {
            log.warn("{} {} is for order {}, which does not exist", eventType, eventId, orderId);
        }
        processedEvents.save(new ProcessedEvent(eventId, eventType));
    }
}
