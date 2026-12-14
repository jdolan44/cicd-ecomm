package com.fantastic.order.messaging;

import com.fantastic.order.service.OrderService;
import org.springframework.stereotype.Component;

@Component
public class InventoryReservationFailedHandler implements OrderInventoryHandler<InventoryReservationFailed> {

    private final OrderService orders;

    public InventoryReservationFailedHandler(OrderService orders) {
        this.orders = orders;
    }

    @Override
    public String eventType() {
        return InventoryReservationFailed.TYPE;
    }

    @Override
    public Class<InventoryReservationFailed> eventClass() {
        return InventoryReservationFailed.class;
    }

    @Override
    public void handle(InventoryReservationFailed event) {
        var payload = event.payload();
        orders.rejectOrder(event.eventId(), payload.orderId(), payload.reason());
    }
}
