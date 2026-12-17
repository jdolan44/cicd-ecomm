package com.fantastic.inventory;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import com.fantastic.inventory.entity.InventoryEvent;
import com.fantastic.inventory.entity.InventoryReservation;
import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.events.InventoryEventFactory;
import com.fantastic.inventory.events.InventoryEventFactory.ReservedItem;
import com.fantastic.inventory.exception.ProductValidationException;
import com.fantastic.inventory.repository.InventoryEventRepository;
import com.fantastic.inventory.repository.InventoryReservationRepository;
import com.fantastic.inventory.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductReservationTest {
    private final ProductRepository products = mock(ProductRepository.class);
    private final InventoryEventRepository events = mock(InventoryEventRepository.class);
    private final InventoryReservationRepository reservations = mock(InventoryReservationRepository.class);
    private final ObjectMapper json = new ObjectMapper();
    private final ProductService service =
            new ProductService(products, new InventoryEventFactory(json, "inventory-events"), events, reservations,
                    new SimpleMeterRegistry());
    private final UUID orderId = UUID.randomUUID();

    @Test
    void reservesCombinedItemsAndReleasesStockOnlyOnce() {
        var reservation = pendingReservation();
        var product = productWithStock(7);
        when(products.findForUpdate(42L)).thenReturn(Optional.of(product));
        var items = List.of(new ReservedItem(42, 2), new ReservedItem(42, 3));

        service.reserveInventory(orderId, items);
        service.reserveInventory(orderId, items);
        assertEquals(2, product.getStockQuantity());
        assertEquals(Map.of(42L, 5), reservation.getQuantities());
        assertEquals(InventoryReservation.Status.RESERVED, reservation.getStatus());

        service.releaseInventory(orderId);
        service.releaseInventory(orderId);
        assertEquals(7, product.getStockQuantity());
        assertEquals(InventoryReservation.Status.CANCELLED, reservation.getStatus());

        var saved = ArgumentCaptor.forClass(InventoryEvent.class);
        verify(events, times(2)).save(saved.capture());
        var reserved = saved.getAllValues().get(0);
        var released = saved.getAllValues().get(1);
        assertEquals("InventoryReserved", reserved.getEventType());
        assertEquals("InventoryReleased", released.getEventType());
        assertEquals(reservation.getReservationId().toString(), json.readTree(reserved.getPayload())
                .at("/payload/reservationId").asString());
        assertEquals(reservation.getReservationId().toString(), json.readTree(released.getPayload())
                .at("/payload/reservationId").asString());
        assertEquals(5, json.readTree(reserved.getPayload()).at("/payload/items/0/quantity").asInt());
    }

    @Test
    void failureLeavesAllStockIntactAndRecordsUnavailableProducts() {
        var reservation = pendingReservation();
        var available = productWithStock(7);
        var discontinued = productWithStock(7);
        discontinued.setDiscontinued(true);
        when(products.findForUpdate(10L)).thenReturn(Optional.of(available));
        when(products.findForUpdate(20L)).thenReturn(Optional.of(productWithStock(1)));
        when(products.findForUpdate(30L)).thenReturn(Optional.of(discontinued));

        service.reserveInventory(orderId, List.of(
                new ReservedItem(40, 2), new ReservedItem(30, 2),
                new ReservedItem(20, 2), new ReservedItem(10, 2)));

        assertEquals(7, available.getStockQuantity());
        assertEquals(InventoryReservation.Status.FAILED, reservation.getStatus());
        var locks = inOrder(products);
        for (long id : List.of(10L, 20L, 30L, 40L)) {
            locks.verify(products).findForUpdate(id);
        }
        var saved = ArgumentCaptor.forClass(InventoryEvent.class);
        verify(events).save(saved.capture());
        assertEquals("InventoryReservationFailed", saved.getValue().getEventType());
        var payload = json.readTree(saved.getValue().getPayload()).path("payload");
        assertEquals("OUT_OF_STOCK", payload.path("reason").asString());
        assertEquals(json.readTree("[20,30,40]"), payload.path("productIds"));
    }

    @Test
    void cancellationBeforePlacementPreventsAReservation() {
        var reservation = pendingReservation();

        service.releaseInventory(orderId);
        service.reserveInventory(orderId, List.of(new ReservedItem(42, 1)));

        assertEquals(InventoryReservation.Status.CANCELLED, reservation.getStatus());
        verifyNoInteractions(products, events);
    }

    @Test
    void rejectsInvalidItemsBeforeTouchingTheDatabase() {
        assertThrows(ProductValidationException.class, () -> service.reserveInventory(orderId, List.of()));
        assertThrows(ProductValidationException.class,
                () -> service.reserveInventory(orderId, List.of(new ReservedItem(42, 0))));
        verifyNoInteractions(products, reservations, events);
    }

    private InventoryReservation pendingReservation() {
        var reservation = new InventoryReservation() {};
        ReflectionTestUtils.setField(reservation, "status", InventoryReservation.Status.PENDING);
        when(reservations.findForUpdate(orderId)).thenReturn(Optional.of(reservation));
        return reservation;
    }

    private static Product productWithStock(int stock) {
        return new Product("Test book", "BOOKS", null, BigDecimal.ONE, stock);
    }
}
