package com.fantastic.order.messaging;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OutboxEvent;
import com.fantastic.order.messaging.factory.OrderEventFactory;
import com.fantastic.order.repository.OutboxEventRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes order events to the outbox table. The events themselves are built by
 * OrderEventFactory; this class only saves them. Nothing here talks to Kafka:
 * OutboxRelay publishes the rows later. Every method must run inside the
 * transaction that changes the order, so the change and its event are
 * committed together or not at all.
 */
@Component
public class OrderOutbox {

    private final OutboxEventRepository repository;
    private final OrderEventFactory events;

    public OrderOutbox(OutboxEventRepository repository, OrderEventFactory events) {
        this.repository = repository;
        this.events = events;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent orderPlaced(Order order) {
        return repository.save(events.orderPlaced(order));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent orderCancelled(Order order) {
        return repository.save(events.orderCancelled(order));
    }
}
