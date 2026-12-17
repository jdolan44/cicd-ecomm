package com.fantastic.inventory.events;

import com.fantastic.inventory.ProductService;
import org.springframework.stereotype.Component;

@Component
public class OrderCancelledHandler implements InventoryOrderHandler<OrderCancelled> {

    private final ProductService products;

    public OrderCancelledHandler(ProductService products) {
        this.products = products;
    }

    @Override
    public String eventType() {
        return OrderCancelled.TYPE;
    }

    @Override
    public Class<OrderCancelled> eventClass() {
        return OrderCancelled.class;
    }

    @Override
    public void handle(OrderCancelled event) {
        products.releaseInventory(event.payload().orderId());
    }
}
