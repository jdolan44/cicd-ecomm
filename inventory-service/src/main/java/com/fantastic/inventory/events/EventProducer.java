package com.fantastic.inventory.events;

import com.fantastic.inventory.entity.InventoryEvent;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

@Service
public class EventProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;

    public EventProducer(KafkaTemplate<String, String> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public CompletableFuture<SendResult<String, String>> publish(InventoryEvent event) {
        return kafkaTemplate.send(event.getTopic(), event.getOrderId().toString(), event.getPayload());
    }
}
