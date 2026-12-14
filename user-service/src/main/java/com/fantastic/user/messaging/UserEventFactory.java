package com.fantastic.user.messaging;

import com.fantastic.user.entity.OutboxEvent;
import com.fantastic.user.entity.User;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Component
public class UserEventFactory
{
    private static final String TOPIC = "user-events";
    private static final String USER_REGISTERED_EVENT_TYPE = "UserRegistered";
    private static final String USER_DEACTIVATED_EVENT_TYPE = "UserDeactivated";
    private static final int EVENT_VERSION = 1;

    private final JsonMapper jsonMapper;

    public UserEventFactory(JsonMapper jsonMapper)
    {
        this.jsonMapper = jsonMapper;
    }

    public OutboxEvent createUserRegisteredOutboxEvent(User user)
    {
        UserRegisteredPayload payload = new UserRegisteredPayload(user.getId(),
                                                                  user.getIdentityIssuer(),
                                                                  user.getIdentitySubject(),
                                                                  user.getStatus().name());

        return createOutboxEvent(user,
                                 USER_REGISTERED_EVENT_TYPE,
                                 user.getCreatedAt(),
                                 payload);
    }

    public OutboxEvent createUserDeactivatedOutboxEvent(User user)
    {
        UserDeactivatedPayload payload = new UserDeactivatedPayload(user.getId());

        return createOutboxEvent(user,
                                 USER_DEACTIVATED_EVENT_TYPE,
                                 user.getDeactivatedAt(),
                                 payload);
    }

    private OutboxEvent createOutboxEvent(User user, String eventType,
                                          Instant occurredAt, Object payload)
    {
        UUID eventId = UUID.randomUUID();

        UserEventEnvelope event = new UserEventEnvelope(eventId.toString(),
                                                        eventType,
                                                        EVENT_VERSION,
                                                        occurredAt.toString(),
                                                        payload);

        String message = jsonMapper.writeValueAsString(event);

        return new OutboxEvent(eventId, TOPIC, user.getId().toString(), message);
    }

    private record UserEventEnvelope(String eventId,
                                     String eventType,
                                     int eventVersion,
                                     String occurredAt,
                                     Object payload) { }

    private record UserRegisteredPayload(Long userId, String issuer, String subject, String status) { }

    private record UserDeactivatedPayload(Long userId) { }
}
