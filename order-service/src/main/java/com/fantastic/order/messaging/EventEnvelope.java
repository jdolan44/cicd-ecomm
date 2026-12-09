package com.fantastic.order.messaging;

import java.util.UUID;

/**
 * The envelope every event shares (see contracts/events). occurredAt is an
 * ISO-8601 instant, written as a string so its format never depends on
 * Jackson settings.
 */
public record EventEnvelope<T>(UUID eventId, String eventType, int eventVersion, String occurredAt, T payload) {
}
