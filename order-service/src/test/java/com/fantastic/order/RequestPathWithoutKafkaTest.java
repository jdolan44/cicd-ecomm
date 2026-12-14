package com.fantastic.order;

import com.fantastic.order.controller.OrderController;
import com.fantastic.order.messaging.EventProducer;
import com.fantastic.order.messaging.OrderEventRelay;
import com.fantastic.order.messaging.factory.OrderEventFactory;
import com.fantastic.order.service.KnownUserService;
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
 * The request path (controller, services, event factory) has no way to reach
 * Kafka: none of them holds or receives a KafkaOperations/KafkaTemplate, or
 * the EventProducer that wraps one. Only OrderEventRelay publishes, through
 * EventProducer.
 */
class RequestPathWithoutKafkaTest {

    private static boolean holds(Class<?> type, Class<?> client) {
        boolean field = Arrays.stream(type.getDeclaredFields())
                .map(Field::getType)
                .anyMatch(client::isAssignableFrom);
        boolean parameter = Arrays.stream(type.getDeclaredConstructors())
                .map(Constructor::getParameterTypes)
                .flatMap(Arrays::stream)
                .anyMatch(client::isAssignableFrom);
        return field || parameter;
    }

    @Test void controllerServicesAndFactoryNeverHoldAKafkaClient() {
        for (Class<?> type : List.of(OrderController.class, OrderService.class, KnownUserService.class,
                OrderEventFactory.class)) {
            assertFalse(holds(type, KafkaOperations.class), type.getSimpleName() + " must not talk to Kafka directly");
            assertFalse(holds(type, EventProducer.class), type.getSimpleName() + " must not publish events itself");
        }
    }

    @Test void theRelayIsWhatPublishes() {
        assertTrue(holds(OrderEventRelay.class, EventProducer.class));
        assertTrue(holds(EventProducer.class, KafkaOperations.class));
    }
}
