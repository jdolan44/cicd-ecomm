package com.fantastic.order.messaging;

import com.fantastic.order.config.OrderKafkaProperties;
import com.fantastic.order.entity.OutboxEvent;
import com.fantastic.order.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Publishes outbox rows to Kafka, oldest first, and marks each one published
 * once the broker has acknowledged it. This is the only class in
 * order-service that sends to Kafka.
 *
 * <p>Delivery is at least once: if the service stops between the broker's
 * acknowledgement and the commit, the event is sent again on the next poll.
 * Consumers recognise the repeat by its eventId. When a send fails the batch
 * stops there, so a later event of the same order is never published before
 * an earlier one.
 */
@Component
@ConditionalOnProperty(prefix = "order.kafka.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxEventRepository outbox;
    private final KafkaOperations<String, String> kafka;
    private final TransactionOperations transactions;
    private final int batchSize;
    private final Duration sendTimeout;

    public OutboxRelay(OutboxEventRepository outbox, KafkaOperations<String, String> kafka,
                       TransactionOperations transactions, OrderKafkaProperties properties) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.transactions = transactions;
        this.batchSize = properties.relay().batchSize();
        this.sendTimeout = properties.relay().sendTimeout();
    }

    @Scheduled(fixedDelayString = "${order.kafka.relay.interval:500ms}")
    public void relay() {
        int published;
        do {
            published = publishBatch();
        } while (published == batchSize);
    }

    /** Publishes up to one batch; returns how many events were published. */
    public int publishBatch() {
        Integer published = transactions.execute(status -> {
            List<OutboxEvent> batch = outbox.lockUnpublished(batchSize);
            int sent = 0;
            for (OutboxEvent event : batch) {
                if (!send(event)) {
                    break;
                }
                event.markPublished();
                sent++;
            }
            return sent;
        });
        return published == null ? 0 : published;
    }

    private boolean send(OutboxEvent event) {
        try {
            kafka.send(event.getTopic(), event.getMessageKey(), event.getPayload())
                    .get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
            log.info("Published event {} to topic {}", event.getEventId(), event.getTopic());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            log.warn("Could not publish event {} to {}; will retry: {}",
                    event.getEventId(), event.getTopic(), e.toString());
            return false;
        }
    }
}
