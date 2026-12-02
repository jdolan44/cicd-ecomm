package com.fantastic.order.entity;

import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "order_items")
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    /** Position of the line within its order, starting at 1. */
    @Column(nullable = false)
    private int lineNumber;

    /** The inventory-service product ID (int64 in inventory.proto). */
    @Column(nullable = false)
    private Long productId;

    @Column(nullable = false)
    private int quantity;

    /** Price of one unit at the time the order was placed, in cents. */
    @Column(nullable = false)
    private long unitPriceCents;

    protected OrderItem() {
        // for JPA
    }

    OrderItem(Order order, int lineNumber, long productId, int quantity, long unitPriceCents) {
        this.order = order;
        this.lineNumber = lineNumber;
        this.productId = productId;
        this.quantity = quantity;
        this.unitPriceCents = unitPriceCents;
    }

    public UUID getId() {
        return id;
    }

    public Order getOrder() {
        return order;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public Long getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }

    public long getUnitPriceCents() {
        return unitPriceCents;
    }
}
