package com.fantastic.order.messaging;

import com.fantastic.order.config.OrderKafkaProperties;
import com.fantastic.order.entity.OrderEvent;
import com.fantastic.order.repository.OrderEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderEventRelayTest {

    static final int BATCH = 3;

    @Mock OrderEventRepository outbox;
    @Mock KafkaOperations<String, String> kafka;
    OrderEventRelay relay;
    int transactions;

    @BeforeEach
    void create() {
        TransactionOperations counting = new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                transactions++;
                return action.doInTransaction(null);
            }
        };
        relay = new OrderEventRelay(outbox, new EventProducer(kafka), counting, new OrderKafkaProperties(
                new OrderKafkaProperties.Topics("order-events", "inventory-events", "user-events"),
                new OrderKafkaProperties.Relay(true, Duration.ofMillis(500), BATCH, Duration.ofMillis(200))));
    }

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    private static OrderEvent event(String key, String type) {
        return new OrderEvent("order-events", key, "{\"eventType\":\"" + type + "\"}");
    }

    private static CompletableFuture<SendResult<String, String>> acknowledged() {
        return CompletableFuture.completedFuture(new SendResult<>(null, null));
    }

    private static CompletableFuture<SendResult<String, String>> failed() {
        return CompletableFuture.failedFuture(new IllegalStateException("broker down"));
    }

    private void sendsTo(OrderEvent event, CompletableFuture<SendResult<String, String>> result) {
        when(kafka.send(event.getTopic(), event.getMessageKey(), event.getPayload())).thenReturn(result);
    }

    @Test void publishesEachEventWithItsTopicKeyAndPayloadThenMarksItPublished() {
        OrderEvent placed = event("order-1", "OrderPlaced");
        OrderEvent cancelled = event("order-1", "OrderCancelled");
        when(outbox.lockUnpublished(BATCH)).thenReturn(List.of(placed, cancelled));
        sendsTo(placed, acknowledged());
        sendsTo(cancelled, acknowledged());

        assertEquals(2, relay.publishBatch());

        InOrder order = inOrder(kafka);
        order.verify(kafka).send("order-events", "order-1", placed.getPayload());
        order.verify(kafka).send("order-events", "order-1", cancelled.getPayload());
        assertNotNull(placed.getPublishedAt());
        assertNotNull(cancelled.getPublishedAt());
        assertEquals(1, transactions);
    }

    @Test void nothingToPublishSendsNothing() {
        when(outbox.lockUnpublished(BATCH)).thenReturn(List.of());

        assertEquals(0, relay.publishBatch());

        verifyNoInteractions(kafka);
    }

    @Test void aFailedSendStopsTheBatchSoLaterEventsKeepTheirOrder() {
        OrderEvent first = event("order-1", "OrderPlaced");
        OrderEvent second = event("order-2", "OrderPlaced");
        OrderEvent third = event("order-1", "OrderCancelled");
        when(outbox.lockUnpublished(BATCH)).thenReturn(List.of(first, second, third));
        sendsTo(first, acknowledged());
        sendsTo(second, failed());

        assertEquals(1, relay.publishBatch());

        assertNotNull(first.getPublishedAt());
        assertNull(second.getPublishedAt());
        assertNull(third.getPublishedAt());
        verify(kafka, never()).send(third.getTopic(), third.getMessageKey(), third.getPayload());
    }

    @Test void anUnacknowledgedSendIsNotMarkedPublished() {
        OrderEvent event = event("order-1", "OrderPlaced");
        when(outbox.lockUnpublished(BATCH)).thenReturn(List.of(event));
        sendsTo(event, new CompletableFuture<>());   // never completes: times out after 200ms

        assertEquals(0, relay.publishBatch());

        assertNull(event.getPublishedAt());
    }

    @Test void aSendThatThrowsIsNotMarkedPublished() {
        OrderEvent event = event("order-1", "OrderPlaced");
        when(outbox.lockUnpublished(BATCH)).thenReturn(List.of(event));
        when(kafka.send(anyString(), anyString(), anyString())).thenThrow(new IllegalStateException("no metadata"));

        assertEquals(0, relay.publishBatch());

        assertNull(event.getPublishedAt());
    }

    @Test void anInterruptStopsTheBatchAndKeepsTheInterruptFlag() {
        OrderEvent event = event("order-1", "OrderPlaced");
        when(outbox.lockUnpublished(BATCH)).thenReturn(List.of(event));
        sendsTo(event, new CompletableFuture<>());
        Thread.currentThread().interrupt();

        assertEquals(0, relay.publishBatch());

        assertNull(event.getPublishedAt());
        assertTrue(Thread.currentThread().isInterrupted());
    }

    @Test void publishPendingEventsKeepsPollingWhileBatchesAreFull() {
        List<OrderEvent> full = List.of(event("a", "OrderPlaced"), event("b", "OrderPlaced"), event("c", "OrderPlaced"));
        List<OrderEvent> rest = List.of(event("d", "OrderPlaced"));
        when(outbox.lockUnpublished(BATCH)).thenReturn(full, rest);
        when(kafka.send(anyString(), anyString(), anyString())).thenAnswer(call -> acknowledged());

        relay.publishPendingEvents();

        verify(outbox, times(2)).lockUnpublished(BATCH);
        verify(kafka, times(4)).send(anyString(), anyString(), anyString());
        assertEquals(2, transactions);
    }

    @Test void publishPendingEventsStopsAfterAPartialBatch() {
        when(outbox.lockUnpublished(anyInt())).thenReturn(List.of(event("a", "OrderPlaced")));
        when(kafka.send(anyString(), anyString(), anyString())).thenAnswer(call -> acknowledged());

        relay.publishPendingEvents();

        verify(outbox, times(1)).lockUnpublished(BATCH);
    }

    @Test void aTransactionThatReturnsNothingCountsAsNothingPublished() {
        OrderEventRelay withNullResult = new OrderEventRelay(outbox, new EventProducer(kafka), new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return null;
            }
        }, new OrderKafkaProperties(
                new OrderKafkaProperties.Topics("order-events", "inventory-events", "user-events"),
                new OrderKafkaProperties.Relay(true, Duration.ofMillis(500), BATCH, Duration.ofMillis(200))));

        assertEquals(0, withNullResult.publishBatch());
    }
}
