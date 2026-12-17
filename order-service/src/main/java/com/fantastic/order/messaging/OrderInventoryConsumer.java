package com.fantastic.order.messaging;

import com.fantastic.order.messaging.EventDeserializer.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The Kafka entry point for inventory-events. Each message is read by
 * EventDeserializer and handed to the OrderInventoryHandler for its eventType;
 * other event types are ignored. If a handler throws, the listener's error
 * handler (OrderKafkaConfiguration) retries or skips the message. The consumer
 * group is spring.kafka.consumer.group-id (order-service, the group the order-
 * service KafkaUser may read with).
 */
@Component
public class OrderInventoryConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderInventoryConsumer.class);

    private final EventDeserializer deserializer;
    private final Map<String, OrderInventoryHandler<?>> handlers;

    public OrderInventoryConsumer(EventDeserializer deserializer, List<OrderInventoryHandler<?>> handlers) {
        this.deserializer = deserializer;
        this.handlers = handlers.stream()
                .collect(Collectors.toUnmodifiableMap(IntegrationEvent::eventType, Function.identity()));
    }

    /** @throws com.fantastic.order.exception.MalformedEventException if the message cannot be read */
    @KafkaListener(topics = "${order.kafka.topics.inventory-events:inventory-events}")
    public void consume(String message) {
        EventEnvelope envelope = deserializer.readEnvelope(message);
        OrderInventoryHandler<?> handler = handlers.get(envelope.eventType());
        if (handler == null) {
            log.debug("Ignoring {} {}", envelope.eventType(), envelope.eventId());
            return;
        }
        dispatch(handler, envelope);
    }

    private <T extends IntegrationEvent> void dispatch(OrderInventoryHandler<T> handler, EventEnvelope envelope) {
        handler.handle(deserializer.deserialize(envelope, handler.eventClass()));
    }
}
