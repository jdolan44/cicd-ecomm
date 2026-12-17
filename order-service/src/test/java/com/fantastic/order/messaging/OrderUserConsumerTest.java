package com.fantastic.order.messaging;

import com.fantastic.order.exception.MalformedEventException;
import com.fantastic.order.service.KnownUserService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/**
 * user-events are read and dispatched to the handler for their type, which
 * hands them to KnownUserService. What the service then does with known_users
 * is tested in KnownUserServiceTest.
 */
class OrderUserConsumerTest {

    static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    final KnownUserService users = mock(KnownUserService.class);
    final OrderUserConsumer consumer = new OrderUserConsumer(
            new EventDeserializer(JsonMapper.builder().build()),
            List.of(new UserRegisteredHandler(users), new UserDeactivatedHandler(users)));

    /** A UserRegistered payload with the identity and the given extra fields. */
    private static String registered(String moreFields) {
        return Events.envelope(EVENT_ID, "UserRegistered", """
                {"userId": 7, "issuer": "%s", "subject": "alice"%s}""".formatted(Events.ISSUER, moreFields));
    }

    @Test void userRegisteredRegistersTheUserWithItsIdentityAndStatus() {
        consumer.consume(Events.userRegistered(EVENT_ID, 7L, "alice"));

        verify(users).registerUser(EVENT_ID, 7L, Events.ISSUER, "alice", "ACTIVE");
        verifyNoMoreInteractions(users);
    }

    @Test void userRegisteredWithADeactivatedStatusPassesItOn() {
        consumer.consume(registered(", \"status\": \"DEACTIVATED\""));

        verify(users).registerUser(EVENT_ID, 7L, Events.ISSUER, "alice", "DEACTIVATED");
    }

    @Test void userRegisteredWithoutAStatusPassesNone() {
        consumer.consume(registered(""));

        verify(users).registerUser(EVENT_ID, 7L, Events.ISSUER, "alice", null);
    }

    @Test void userRegisteredWithoutAnIssuerIsMalformed() {
        assertThrows(MalformedEventException.class, () -> consumer.consume(
                Events.envelope(EVENT_ID, "UserRegistered", "{\"userId\": 7, \"subject\": \"alice\"}")));

        verifyNoInteractions(users);
    }

    @Test void userRegisteredWithABlankSubjectIsMalformed() {
        assertThrows(MalformedEventException.class, () -> consumer.consume(Events.envelope(EVENT_ID,
                "UserRegistered", "{\"userId\": 7, \"issuer\": \"%s\", \"subject\": \" \"}".formatted(Events.ISSUER))));

        verifyNoInteractions(users);
    }

    @Test void userDeactivatedDeactivatesTheUser() {
        consumer.consume(Events.userDeactivated(EVENT_ID, 7L));

        verify(users).deactivateUser(EVENT_ID, 7L);
        verifyNoMoreInteractions(users);
    }

    @Test void otherEventTypesAreIgnored() {
        consumer.consume(Events.envelope(EVENT_ID, "UserRenamed", "{\"userId\": 7}"));
        consumer.consume(Events.inventoryReserved(EVENT_ID, UUID.randomUUID()));

        verifyNoInteractions(users);
    }

    @Test void unknownPayloadFieldsAreIgnored() {
        consumer.consume(Events.envelope(EVENT_ID, "UserDeactivated", "{\"userId\": 7, \"reason\": \"left\"}"));

        verify(users).deactivateUser(EVENT_ID, 7L);
    }

    @Test void anEventWithoutAUserIdIsMalformed() {
        assertThrows(MalformedEventException.class,
                () -> consumer.consume(Events.envelope(EVENT_ID, "UserDeactivated", "{}")));
        assertThrows(MalformedEventException.class,
                () -> consumer.consume(Events.envelope(EVENT_ID, "UserRegistered", "{\"status\": \"ACTIVE\"}")));

        verifyNoInteractions(users);
    }

    @Test void aMessageThatIsNotJsonIsMalformed() {
        assertThrows(MalformedEventException.class, () -> consumer.consume("{"));

        verifyNoInteractions(users);
    }

    @Test void aServiceFailureReachesTheKafkaContainer() {
        IllegalStateException failure = new IllegalStateException("Database unavailable");
        doThrow(failure).when(users).deactivateUser(EVENT_ID, 7L);

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> consumer.consume(Events.userDeactivated(EVENT_ID, 7L))));
    }
}
