package com.fantastic.order.messaging;

/**
 * An event in the envelope every service shares (contracts/events): the
 * events order-service publishes and the ones it consumes.
 */
public interface IntegrationEvent {
    String eventType();
}
