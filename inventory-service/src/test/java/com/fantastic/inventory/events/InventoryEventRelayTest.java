package com.fantastic.inventory.events;

import com.fantastic.inventory.entity.InventoryEvent;
import com.fantastic.inventory.repository.InventoryEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryEventRelayTest {
    @Mock private InventoryEventRepository events;
    @Mock private KafkaTemplate<String, String> kafka;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private TransactionStatus transaction;

    private InventoryEventRelay relay;
    private InventoryEvent event;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenReturn(transaction);
        relay = new InventoryEventRelay(events, new EventProducer(kafka), transactionManager);
        event = new InventoryEventFactory(new ObjectMapper(), "inventory-events")
                .createInventoryReleased(UUID.randomUUID(), UUID.randomUUID());
    }

    @Test
    void retriesFailedSendAndMarksPublishedOnlyAfterKafkaAcknowledges() {
        when(events.findFirstByPublishedAtIsNullOrderByOccurredAtAscEventIdAsc())
                .thenReturn(Optional.of(event))
                .thenReturn(Optional.of(event))
                .thenReturn(Optional.empty());
        var brokerFailure = new IllegalStateException("Broker unavailable");
        when(kafka.send(event.getTopic(), event.getOrderId().toString(), event.getPayload()))
                .thenReturn(CompletableFuture.failedFuture(brokerFailure))
                .thenReturn(CompletableFuture.<SendResult<String, String>>completedFuture(null));

        var failure = assertThrows(IllegalStateException.class, relay::publishPendingEvents);
        assertSame(brokerFailure, failure.getCause().getCause());
        assertNull(event.getPublishedAt());
        verify(transactionManager).rollback(transaction);
        verify(transactionManager, never()).commit(transaction);

        relay.publishPendingEvents();

        assertNotNull(event.getPublishedAt());
        verify(kafka, times(2)).send(event.getTopic(), event.getOrderId().toString(), event.getPayload());
        verify(transactionManager, times(2)).commit(transaction);
    }
}
