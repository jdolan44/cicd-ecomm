package com.fantastic.order.messaging;

import com.fantastic.order.service.OrderService;
import org.springframework.stereotype.Component;

@Component
public class InventoryReleasedHandler implements OrderInventoryHandler<InventoryReleased> {

    private final OrderService orders;

    public InventoryReleasedHandler(OrderService orders) {
        this.orders = orders;
    }

    @Override
    public String eventType() {
        return InventoryReleased.TYPE;
    }

    @Override
    public Class<InventoryReleased> eventClass() {
        return InventoryReleased.class;
    }

    @Override
    public void handle(InventoryReleased event) {
        orders.recordInventoryReleased(event.eventId(), event.payload().orderId());
    }
}
