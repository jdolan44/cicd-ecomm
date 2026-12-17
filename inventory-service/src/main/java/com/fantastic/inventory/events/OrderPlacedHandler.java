package com.fantastic.inventory.events;

import com.fantastic.inventory.ProductService;
import com.fantastic.inventory.events.InventoryEventFactory.ReservedItem;
import org.springframework.stereotype.Component;

@Component
public class OrderPlacedHandler implements InventoryOrderHandler<OrderPlaced> {

    private final ProductService products;

    public OrderPlacedHandler(ProductService products) {
        this.products = products;
    }

    @Override
    public String eventType() {
        return OrderPlaced.TYPE;
    }

    @Override
    public Class<OrderPlaced> eventClass() {
        return OrderPlaced.class;
    }

    @Override
    public void handle(OrderPlaced event) {
        var payload = event.payload();
        var items = payload.items().stream()
                .map(item -> new ReservedItem(item.productId(), item.quantity()))
                .toList();
        products.reserveInventory(payload.orderId(), items);
    }
}
