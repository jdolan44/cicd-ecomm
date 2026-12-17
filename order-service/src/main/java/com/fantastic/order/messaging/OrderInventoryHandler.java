package com.fantastic.order.messaging;

/** Handles one event type from inventory-events; OrderInventoryConsumer picks the handler by eventType. */
public interface OrderInventoryHandler<T extends IntegrationEvent> extends IntegrationEvent {
    Class<T> eventClass();

    void handle(T event);
}
