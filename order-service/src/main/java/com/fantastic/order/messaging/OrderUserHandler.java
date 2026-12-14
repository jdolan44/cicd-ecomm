package com.fantastic.order.messaging;

/** Handles one event type from user-events; OrderUserConsumer picks the handler by eventType. */
public interface OrderUserHandler<T extends IntegrationEvent> extends IntegrationEvent {
    Class<T> eventClass();

    void handle(T event);
}
