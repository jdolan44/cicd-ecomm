package com.fantastic.order.messaging;

import com.fantastic.order.entity.OrderEvent;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

/**
 * Sends an order event to Kafka, on its topic and with its message key. This
 * is the only class in order-service that holds a Kafka client; only
 * OrderEventRelay calls it.
 */
@Service
public class EventProducer {

    private final KafkaOperations<String, String> kafka;

    public EventProducer(KafkaOperations<String, String> kafka) {
        this.kafka = kafka;
    }

    public CompletableFuture<SendResult<String, String>> publish(OrderEvent event) {
        return kafka.send(event.getTopic(), event.getMessageKey(), event.getPayload());
    }
}
