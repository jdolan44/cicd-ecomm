package com.fantastic.inventory.events;

public interface InventoryOrderHandler<T extends IntegrationEvent> extends IntegrationEvent {
    Class<T> eventClass();

    void handle(T event);
}
