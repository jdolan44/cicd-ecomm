package com.fantastic.inventory.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "inventory_reservations")
public class InventoryReservation {

    public enum Status { PENDING, RESERVED, FAILED, CANCELLED }

    @Id
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    private UUID reservationId;

    @ElementCollection
    @CollectionTable(name = "inventory_reservation_items", joinColumns = @JoinColumn(name = "order_id"))
    @MapKeyColumn(name = "product_id", nullable = false)
    @Column(name = "quantity", nullable = false)
    private Map<Long, Integer> quantities = new HashMap<>();

    protected InventoryReservation() {
    }

    public Status getStatus() {
        return status;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public Map<Long, Integer> getQuantities() {
        return Map.copyOf(quantities);
    }

    public void reserve(Map<Long, Integer> items) {
        reservationId = UUID.randomUUID();
        quantities.putAll(items);
        status = Status.RESERVED;
    }

    public void fail() {
        status = Status.FAILED;
    }

    public void cancel() {
        status = Status.CANCELLED;
    }
}
