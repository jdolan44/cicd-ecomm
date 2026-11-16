package com.fantastic.order.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    /** Sum of quantity * unit price over all items, in cents. */
    @Column(nullable = false)
    private long totalCents;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNumber ASC")
    private List<OrderItem> items = new ArrayList<>();

    protected Order() {
        // for JPA
    }

    /** A new order always starts PENDING. */
    public Order(UUID userId) {
        this.userId = userId;
        this.status = OrderStatus.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    /**
     * Adds a line and keeps the total in step.
     *
     * @throws ArithmeticException if the total no longer fits in a long
     */
    public void addItem(UUID productId, int quantity, long unitPriceCents) {
        long lineCents = Math.multiplyExact((long) quantity, unitPriceCents);
        long newTotal = Math.addExact(totalCents, lineCents);
        items.add(new OrderItem(this, items.size() + 1, productId, quantity, unitPriceCents));
        totalCents = newTotal;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public long getTotalCents() {
        return totalCents;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }
}
