package com.fantastic.inventory.repository;

import com.fantastic.inventory.entity.InventoryReservation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface InventoryReservationRepository extends JpaRepository<InventoryReservation, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO inventory_reservations (order_id, status) VALUES (:orderId, 'PENDING')
            ON CONFLICT (order_id) DO NOTHING
            """, nativeQuery = true)
    void createIfAbsent(UUID orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from InventoryReservation r where r.orderId = :orderId")
    Optional<InventoryReservation> findForUpdate(UUID orderId);

    @Query(value = """
            SELECT COALESCE(SUM(item.quantity), 0)
            FROM inventory_reservation_items item
            JOIN inventory_reservations reservation ON reservation.order_id = item.order_id
            WHERE item.product_id = :productId AND reservation.status = 'RESERVED'
            """, nativeQuery = true)
    long reservedQuantity(Long productId);
}
