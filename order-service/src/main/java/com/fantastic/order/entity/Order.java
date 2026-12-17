package com.fantastic.order.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "orders", indexes = @Index(name = "ix_orders_user_created", columnList = "user_id, created_at"))
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** The user-service ID (int64 in user.proto) of the customer who placed it: its owner. */
    @Column(nullable = false)
    private Long userId;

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

    /**
     * Optimistic lock: a cancellation and an inventory outcome that touch the
     * same order at the same moment cannot both win. The default lets
     * ddl-auto=update add the column to an existing orders table.
     */
    @Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private long version;

    /** Why inventory-service could not reserve the items; set only when REJECTED. */
    @Column(length = 64)
    private String rejectionReason;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNumber ASC")
    private List<OrderItem> items = new ArrayList<>();

    protected Order() {
        // for JPA
    }

    /** A new order always starts PENDING. */
    public Order(long userId) {
        this.userId = userId;
        this.status = OrderStatus.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    /**
     * @throws ArithmeticException if the total no longer fits in a long
     */
    public void addItem(long productId, int quantity, long unitPriceCents) {
        long lineCents = Math.multiplyExact((long) quantity, unitPriceCents);
        long newTotal = Math.addExact(totalCents, lineCents);
        items.add(new OrderItem(this, items.size() + 1, productId, quantity, unitPriceCents));
        totalCents = newTotal;
    }

    /**
     * PENDING to CONFIRMED, once inventory-service has reserved the items.
     *
     * @return false, changing nothing, if the order is no longer PENDING
     *         (a redelivered or late event)
     */
    public boolean confirm() {
        if (status != OrderStatus.PENDING) {
            return false;
        }
        moveTo(OrderStatus.CONFIRMED);
        return true;
    }

    /**
     * PENDING to REJECTED, when inventory-service could not reserve the items.
     *
     * @return false, changing nothing, if the order is no longer PENDING
     */
    public boolean reject(String reason) {
        if (status != OrderStatus.PENDING) {
            return false;
        }
        this.rejectionReason = reason;
        moveTo(OrderStatus.REJECTED);
        return true;
    }

    /**
     * CONFIRMED to CANCELLED. Only a confirmed order holds a reservation to release.
     *
     * @throws IllegalStateException if the order is not CONFIRMED
     */
    public void cancel() {
        if (status != OrderStatus.CONFIRMED) {
            throw new IllegalStateException("Order " + id + " is " + status + ", not CONFIRMED");
        }
        moveTo(OrderStatus.CANCELLED);
    }

    private void moveTo(OrderStatus next) {
        this.status = next;
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Long getUserId() {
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

    public long getVersion() {
        return version;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }
}
