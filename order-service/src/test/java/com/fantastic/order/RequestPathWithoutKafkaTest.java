package com.fantastic.order;

import com.fantastic.order.controller.OrderController;
import com.fantastic.order.messaging.OrderOutbox;
import com.fantastic.order.messaging.OutboxRelay;
import com.fantastic.order.messaging.factory.EventFactory;
import com.fantastic.order.messaging.factory.OrderEventFactory;
import com.fantastic.order.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaOperations;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The request path (controller, service, outbox writer) has no way to reach
 * Kafka: none of them holds or receives a KafkaOperations/KafkaTemplate. Only
 * OutboxRelay does.
 */
class RequestPathWithoutKafkaTest {

    private static boolean reachesKafka(Class<?> type) {
        boolean field = Arrays.stream(type.getDeclaredFields())
                .map(Field::getType)
                .anyMatch(KafkaOperations.class::isAssignableFrom);
        boolean parameter = Arrays.stream(type.getDeclaredConstructors())
                .map(Constructor::getParameterTypes)
                .flatMap(Arrays::stream)
                .anyMatch(KafkaOperations.class::isAssignableFrom);
        return field || parameter;
    }

    @Test void controllerServiceOutboxAndFactoriesNeverHoldAKafkaClient() {
        for (Class<?> type : List.of(OrderController.class, OrderService.class, OrderOutbox.class,
                OrderEventFactory.class, EventFactory.class)) {
            assertFalse(reachesKafka(type), type.getSimpleName() + " must not talk to Kafka directly");
        }
    }

    @Test void theRelayIsWhatPublishes() {
        assertTrue(reachesKafka(OutboxRelay.class));
    }
}
