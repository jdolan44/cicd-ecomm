package com.fantastic.order.messaging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderEventListenersTest {

    @Mock InventoryEventHandler inventoryEvents;
    @Mock UserEventHandler userEvents;
    @InjectMocks OrderEventListeners listeners;

    @Test void inventoryEventsGoToTheInventoryHandler() {
        listeners.onInventoryEvent("{\"eventType\": \"InventoryReserved\"}");

        verify(inventoryEvents).handle("{\"eventType\": \"InventoryReserved\"}");
        verifyNoInteractions(userEvents);
    }

    @Test void userEventsGoToTheUserHandler() {
        listeners.onUserEvent("{\"eventType\": \"UserRegistered\"}");

        verify(userEvents).handle("{\"eventType\": \"UserRegistered\"}");
        verifyNoInteractions(inventoryEvents);
    }
}
