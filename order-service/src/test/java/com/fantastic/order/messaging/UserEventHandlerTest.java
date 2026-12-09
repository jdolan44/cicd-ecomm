package com.fantastic.order.messaging;

import com.fantastic.order.entity.KnownUser;
import com.fantastic.order.entity.KnownUserStatus;
import com.fantastic.order.entity.ProcessedEvent;
import com.fantastic.order.exception.MalformedEventException;
import com.fantastic.order.repository.KnownUserRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserEventHandlerTest {

    static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    @Mock KnownUserRepository users;
    @Mock ProcessedEventRepository processed;
    UserEventHandler handler;

    @BeforeEach
    void create() {
        handler = new UserEventHandler(users, processed, JsonMapper.builder().build());
    }

    private KnownUser savedUser() {
        ArgumentCaptor<KnownUser> saved = ArgumentCaptor.forClass(KnownUser.class);
        verify(users).save(saved.capture());
        return saved.getValue();
    }

    private ProcessedEvent recorded() {
        ArgumentCaptor<ProcessedEvent> saved = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processed).save(saved.capture());
        return saved.getValue();
    }

    @Test void userRegisteredAddsAnActiveKnownUser() {
        handler.handle(Events.userRegistered(EVENT_ID, 7L));

        KnownUser user = savedUser();
        assertEquals(7L, user.getUserId());
        assertEquals(KnownUserStatus.ACTIVE, user.getStatus());
        assertNotNull(user.getUpdatedAt());
        assertEquals(EVENT_ID, recorded().getEventId());
        assertEquals("UserRegistered", recorded().getEventType());
    }

    @Test void userRegisteredWithADeactivatedStatusIsStoredDeactivated() {
        handler.handle(Events.envelope(EVENT_ID, "UserRegistered", "{\"userId\": 7, \"status\": \"DEACTIVATED\"}"));

        assertEquals(KnownUserStatus.DEACTIVATED, savedUser().getStatus());
    }

    @Test void userRegisteredWithoutAStatusCountsAsActive() {
        handler.handle(Events.envelope(EVENT_ID, "UserRegistered", "{\"userId\": 7}"));

        assertEquals(KnownUserStatus.ACTIVE, savedUser().getStatus());
    }

    @Test void userRegisteredForAKnownUserChangesNothing() {
        when(users.existsById(7L)).thenReturn(true);

        handler.handle(Events.userRegistered(EVENT_ID, 7L));

        verify(users, never()).save(any());
        assertEquals(EVENT_ID, recorded().getEventId());
    }

    @Test void userDeactivatedDeactivatesAKnownUser() {
        KnownUser known = new KnownUser(7L, KnownUserStatus.ACTIVE);
        when(users.findById(7L)).thenReturn(Optional.of(known));

        handler.handle(Events.userDeactivated(EVENT_ID, 7L));

        assertSame(known, savedUser());
        assertEquals(KnownUserStatus.DEACTIVATED, known.getStatus());
        assertEquals("UserDeactivated", recorded().getEventType());
    }

    @Test void userDeactivatedForAnUnknownUserAddsThemDeactivated() {
        when(users.findById(7L)).thenReturn(Optional.empty());

        handler.handle(Events.userDeactivated(EVENT_ID, 7L));

        KnownUser user = savedUser();
        assertEquals(7L, user.getUserId());
        assertEquals(KnownUserStatus.DEACTIVATED, user.getStatus());
    }

    @Test void deactivatingTwiceKeepsTheUserDeactivated() {
        KnownUser known = new KnownUser(7L, KnownUserStatus.DEACTIVATED);
        when(users.findById(7L)).thenReturn(Optional.of(known));

        handler.handle(Events.userDeactivated(EVENT_ID, 7L));

        assertEquals(KnownUserStatus.DEACTIVATED, known.getStatus());
        assertFalse(known.deactivate());
    }

    @Test void aRedeliveredEventChangesNothing() {
        when(processed.existsById(EVENT_ID)).thenReturn(true);

        handler.handle(Events.userDeactivated(EVENT_ID, 7L));

        verifyNoInteractions(users);
        verify(processed, never()).save(any());
    }

    @Test void otherEventTypesAreIgnored() {
        handler.handle(Events.envelope(EVENT_ID, "UserRenamed", "{\"userId\": 7}"));

        verifyNoInteractions(users, processed);
    }

    @Test void anEventWithoutAUserIdIsMalformed() {
        assertThrows(MalformedEventException.class,
                () -> handler.handle(Events.envelope(EVENT_ID, "UserDeactivated", "{}")));

        verifyNoInteractions(users);
        verify(processed, never()).save(any());
    }

    @Test void aMessageThatIsNotJsonIsMalformed() {
        assertThrows(MalformedEventException.class, () -> handler.handle("{"));

        verifyNoInteractions(users, processed);
    }
}
