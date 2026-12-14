package com.fantastic.order.messaging;

import com.fantastic.order.service.OrderService;
import org.springframework.stereotype.Component;

@Component
public class InventoryReservedHandler implements OrderInventoryHandler<InventoryReserved> {

    private final OrderService orders;

    public InventoryReservedHandler(OrderService orders) {
        this.orders = orders;
    }

    @Override
    public String eventType() {
        return InventoryReserved.TYPE;
    }

    @Override
    public Class<InventoryReserved> eventClass() {
        return InventoryReserved.class;
    }

    @Override
    public void handle(InventoryReserved event) {
        orders.confirmOrder(event.eventId(), event.payload().orderId());
    }
}
