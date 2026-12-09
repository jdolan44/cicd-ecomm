package com.fantastic.inventory.events;

import com.fantastic.inventory.events.EventDeserializer.EventEnvelope;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class InventoryOrderConsumer {

    private final EventDeserializer deserializer;
    private final Map<String, InventoryOrderHandler<?>> handlers;

    public InventoryOrderConsumer(EventDeserializer deserializer, List<InventoryOrderHandler<?>> handlers) {
        this.deserializer = deserializer;
        this.handlers = handlers.stream()
                .collect(Collectors.toUnmodifiableMap(IntegrationEvent::eventType, Function.identity()));
    }

    @KafkaListener(topics = "${inventory.kafka.order-topic:order-events}")
    public void consume(@Payload(required = false) String message) {
        if (message == null) {
            return;
        }

        EventEnvelope envelope = deserializer.readEnvelope(message);
        InventoryOrderHandler<?> handler = handlers.get(envelope.eventType());
        if (handler != null) {
            dispatch(handler, envelope);
        }
    }

    private <T extends IntegrationEvent> void dispatch(InventoryOrderHandler<T> handler, EventEnvelope envelope) {
        handler.handle(deserializer.deserialize(envelope, handler.eventClass()));
    }
}
