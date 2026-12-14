package com.fantastic.order.messaging;

import com.fantastic.order.config.OrderKafkaProperties;
import com.fantastic.order.entity.OrderEvent;
import com.fantastic.order.repository.OrderEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Publishes outbox rows (OrderEvent) to Kafka through EventProducer, oldest
 * first, and marks each one published once the broker has acknowledged it.
 *
 * <p>Delivery is at least once: if the service stops between the broker's
 * acknowledgement and the commit, the event is sent again on the next poll.
 * Consumers recognise the repeat by its eventId. When a send fails the batch
 * stops there, so a later event of the same order is never published before
 * an earlier one.
 */
@Component
@ConditionalOnProperty(prefix = "order.kafka.relay", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OrderEventRelay {

    private static final Logger log = LoggerFactory.getLogger(OrderEventRelay.class);

    private final OrderEventRepository events;
    private final EventProducer producer;
    private final TransactionOperations transactions;
    private final int batchSize;
    private final Duration sendTimeout;

    public OrderEventRelay(OrderEventRepository events, EventProducer producer,
                           TransactionOperations transactions, OrderKafkaProperties properties) {
        this.events = events;
        this.producer = producer;
        this.transactions = transactions;
        this.batchSize = properties.relay().batchSize();
        this.sendTimeout = properties.relay().sendTimeout();
    }

    @Scheduled(fixedDelayString = "${order.kafka.relay.interval:500ms}")
    public void publishPendingEvents() {
        int published;
        do {
            published = publishBatch();
        } while (published == batchSize);
    }

    /** Publishes up to one batch; returns how many events were published. */
    public int publishBatch() {
        Integer published = transactions.execute(status -> {
            List<OrderEvent> batch = events.lockUnpublished(batchSize);
            int sent = 0;
            for (OrderEvent event : batch) {
                if (!publish(event)) {
                    break;
                }
                event.markPublished();
                sent++;
            }
            return sent;
        });
        return published == null ? 0 : published;
    }

    private boolean publish(OrderEvent event) {
        try {
            producer.publish(event).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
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
