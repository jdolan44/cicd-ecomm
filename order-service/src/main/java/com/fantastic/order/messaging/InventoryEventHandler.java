package com.fantastic.order.messaging;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.ProcessedEvent;
import com.fantastic.order.exception.MalformedEventException;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

/**
 * Moves orders along their life cycle from inventory-service's answers:
 * InventoryReserved confirms a PENDING order, InventoryReservationFailed
 * rejects it, InventoryReleased acknowledges a cancellation.
 *
 * <p>Idempotent: the eventId is recorded in the same transaction as the status
 * change, so a redelivered event changes nothing; and a status only moves
 * forward from PENDING, so a late or out-of-date event cannot undo another.
 */
@Service
public class InventoryEventHandler {

    public static final String INVENTORY_RESERVED = "InventoryReserved";
    public static final String INVENTORY_RESERVATION_FAILED = "InventoryReservationFailed";
    public static final String INVENTORY_RELEASED = "InventoryReleased";

    private static final Logger log = LoggerFactory.getLogger(InventoryEventHandler.class);

    /** The payload fields order-service reads, from any of the three events. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record InventoryPayload(UUID orderId, String reason) {
    }

    private final OrderRepository orders;
    private final ProcessedEventRepository processed;
    private final JsonMapper json;

    public InventoryEventHandler(OrderRepository orders, ProcessedEventRepository processed, JsonMapper json) {
        this.orders = orders;
        this.processed = processed;
        this.json = json;
    }

    /** @throws MalformedEventException if the message cannot be read */
    @Transactional
    public void handle(String message) {
        IncomingEvent event = IncomingEvent.parse(json, message);
        if (!isInventoryOutcome(event.eventType())) {
            log.debug("Ignoring {} {}", event.eventType(), event.eventId());
            return;
        }
        if (processed.existsById(event.eventId())) {
            log.info("Skipping {} {}: already handled", event.eventType(), event.eventId());
            return;
        }

        InventoryPayload payload = event.payloadAs(json, InventoryPayload.class);
        if (payload.orderId() == null) {
            throw new MalformedEventException(event.eventType() + " " + event.eventId() + " has no orderId");
        }
        Optional<Order> order = orders.findById(payload.orderId());
        if (order.isPresent()) {
            apply(event, order.get(), payload);
        } else {
            log.warn("{} {} is for order {}, which does not exist", event.eventType(), event.eventId(), payload.orderId());
        }
        processed.save(new ProcessedEvent(event.eventId(), event.eventType()));
    }

    private static boolean isInventoryOutcome(String eventType) {
        return INVENTORY_RESERVED.equals(eventType)
                || INVENTORY_RESERVATION_FAILED.equals(eventType)
                || INVENTORY_RELEASED.equals(eventType);
    }

    private static void apply(IncomingEvent event, Order order, InventoryPayload payload) {
        boolean changed = switch (event.eventType()) {
            case INVENTORY_RESERVED -> order.confirm();
            case INVENTORY_RESERVATION_FAILED -> order.reject(payload.reason());
            default -> false; // INVENTORY_RELEASED: the order was already CANCELLED when OrderCancelled was written
        };
        if (changed) {
            log.info("Order {} is now {} ({} {})", order.getId(), order.getStatus(), event.eventType(), event.eventId());
        } else {
            log.info("{} {} leaves order {} {}", event.eventType(), event.eventId(), order.getId(), order.getStatus());
        }
    }
}
