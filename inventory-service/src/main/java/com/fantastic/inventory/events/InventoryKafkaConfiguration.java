package com.fantastic.inventory.events;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods = false)
class InventoryKafkaConfiguration {

    @Bean
    DefaultErrorHandler inventoryOrderErrorHandler() {
        var handler = new DefaultErrorHandler(new FixedBackOff(1000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(EventDeserializer.InvalidOrderEventException.class);
        return handler;
    }
}
