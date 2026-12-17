package com.fantastic.user.messaging;

import com.fantastic.user.entity.OutboxEvent;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
public class UserEventPublisher
{
    private final KafkaTemplate<String, String> kafkaTemplate;

    public UserEventPublisher(KafkaTemplate<String, String> kafkaTemplate)
    {
        this.kafkaTemplate = kafkaTemplate;
    }

    public CompletableFuture<SendResult<String, String>> publish(OutboxEvent event)
    {
        return kafkaTemplate.send(event.getTopic(), event.getMessageKey(), event.getPayload());
    }
}
