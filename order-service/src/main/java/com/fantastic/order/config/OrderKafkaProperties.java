package com.fantastic.order.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Topic names and outbox relay settings ({@code order.kafka.*}). The broker
 * address and security settings are the standard {@code spring.kafka.*} ones.
 */
@ConfigurationProperties(prefix = "order.kafka")
public record OrderKafkaProperties(@DefaultValue Topics topics, @DefaultValue Relay relay) {

    /**
     * @param orderEvents     where OrderPlaced and OrderCancelled are published
     * @param inventoryEvents InventoryReserved, InventoryReservationFailed, InventoryReleased
     * @param userEvents      UserRegistered, UserDeactivated
     */
    public record Topics(
            @DefaultValue("order-events") String orderEvents,
            @DefaultValue("inventory-events") String inventoryEvents,
            @DefaultValue("user-events") String userEvents) {
    }

    /**
     * @param enabled     false stops the relay (the outbox still fills)
     * @param interval    pause between two polls of the outbox
     * @param batchSize   most events published per poll
     * @param sendTimeout how long the relay waits for Kafka to acknowledge one event
     */
    public record Relay(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("500ms") Duration interval,
            @DefaultValue("100") int batchSize,
            @DefaultValue("20s") Duration sendTimeout) {
    }
}
