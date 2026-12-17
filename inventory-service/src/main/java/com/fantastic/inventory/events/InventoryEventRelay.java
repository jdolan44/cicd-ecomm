package com.fantastic.inventory.events;

import com.fantastic.inventory.entity.InventoryEvent;
import com.fantastic.inventory.repository.InventoryEventRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

@Component
@ConditionalOnProperty(name = "inventory.kafka.relay.enabled", matchIfMissing = true)
public class InventoryEventRelay {

    private static final Logger LOGGER = Logger.getLogger(InventoryEventRelay.class.getName());
    private static final int BATCH_SIZE = 25;
    private static final long ACK_TIMEOUT_SECONDS = 15;

    private final InventoryEventRepository events;
    private final EventProducer producer;
    private final TransactionTemplate transaction;

    public InventoryEventRelay(InventoryEventRepository events, EventProducer producer,
                               PlatformTransactionManager transactionManager) {
        this.events = events;
        this.producer = producer;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${inventory.kafka.relay.poll-interval-ms:1000}")
    public void publishPendingEvents() {
        for (int i = 0; i < BATCH_SIZE; i++) {
            if (!Boolean.TRUE.equals(transaction.execute(status -> publishNextEvent()))) {
                return;
            }
        }
    }

    private boolean publishNextEvent() {
        InventoryEvent event = events.findFirstByPublishedAtIsNullOrderByOccurredAtAscEventIdAsc().orElse(null);
        if (event == null) {
            return false;
        }

        String publication = "inventory event " + event.getEventId() + " (" + event.getEventType()
                + ") to Kafka topic " + event.getTopic();
        try {
            producer.publish(event).get(ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException | ExecutionException | TimeoutException | RuntimeException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            String failure = "Unable to confirm publication of " + publication;
            LOGGER.log(Level.WARNING, failure, exception);
            throw new IllegalStateException(failure, exception);
        }

        event.markPublished();
        LOGGER.info(() -> "Published " + publication);
        return true;
    }
}
