package com.fantastic.order;

import com.fantastic.order.client.UserClient;
import com.fantastic.order.entity.KnownUser;
import com.fantastic.order.entity.KnownUserStatus;
import com.fantastic.order.entity.ProcessedEvent;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.repository.KnownUserRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import com.fantastic.order.service.Customer;
import com.fantastic.order.service.KnownUserService;
import io.grpc.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;
import java.util.UUID;

import static com.fantastic.order.TestTokens.ALICE;
import static com.fantastic.order.TestTokens.BOB;
import static com.fantastic.order.TestTokens.ISSUER;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class KnownUserServiceTest {

    static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    static final Customer CUSTOMER = TestTokens.customerOf(ALICE);

    @Mock KnownUserRepository users;
    @Mock ProcessedEventRepository processedEvents;
    @Mock UserClient userService;
    KnownUserService service;

    @BeforeEach
    void createService() {
        service = new KnownUserService(users, processedEvents, userService);
    }

    private void notInKnownUsers() {
        when(users.findByIssuerAndSubject(ISSUER, ALICE)).thenReturn(Optional.empty());
    }

    private void userServiceHas(long userId, boolean active) {
        when(userService.findByIdentity(ISSUER, ALICE))
                .thenReturn(Optional.of(new UserClient.RemoteUser(userId, active)));
    }

    private KnownUser savedUser() {
        ArgumentCaptor<KnownUser> saved = ArgumentCaptor.forClass(KnownUser.class);
        verify(users).save(saved.capture());
        return saved.getValue();
    }

    private ProcessedEvent recordedEvent() {
        ArgumentCaptor<ProcessedEvent> saved = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processedEvents).save(saved.capture());
        return saved.getValue();
    }

    // requireActiveCustomer / userIdOf tests (requests with a token)

    @Test void anActiveKnownCustomerMayOrderAsTheirUser() {
        when(users.findByIssuerAndSubject(ISSUER, ALICE))
                .thenReturn(Optional.of(new KnownUser(7L, ISSUER, ALICE, KnownUserStatus.ACTIVE)));

        assertEquals(7L, service.requireActiveCustomer(CUSTOMER));

        verifyNoInteractions(processedEvents, userService);
        verify(users, never()).save(any());
    }

    @Test void aLoginUserServiceDoesNotKnowEitherIsRejectedAsNotFound() {
        notInKnownUsers();
        when(userService.findByIdentity(ISSUER, ALICE)).thenReturn(Optional.empty());

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> service.requireActiveCustomer(CUSTOMER));

        assertEquals(OrderRejectedException.Reason.USER_NOT_FOUND, failure.getReason());
        assertEquals("No user is registered for this login", failure.getMessage());
        verify(users, never()).save(any());
    }

    @Test void aLoginNotInKnownUsersButActiveInUserServiceMayOrderAndIsRemembered() {
        notInKnownUsers();
        userServiceHas(7L, true);
        when(users.findById(7L)).thenReturn(Optional.empty());

        assertEquals(7L, service.requireActiveCustomer(CUSTOMER));

        KnownUser user = savedUser();
        assertEquals(7L, user.getUserId());
        assertEquals(ISSUER, user.getIssuer());
        assertEquals(ALICE, user.getSubject());
        assertEquals(KnownUserStatus.ACTIVE, user.getStatus());
        verifyNoInteractions(processedEvents);   // no event was handled
    }

    @Test void aLoginDeactivatedInUserServiceIsRejectedAndRemembered() {
        notInKnownUsers();
        userServiceHas(7L, false);
        when(users.findById(7L)).thenReturn(Optional.empty());

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> service.requireActiveCustomer(CUSTOMER));

        assertEquals(OrderRejectedException.Reason.USER_DEACTIVATED, failure.getReason());
        assertEquals("User 7 is not active", failure.getMessage());
        assertEquals(KnownUserStatus.DEACTIVATED, savedUser().getStatus());
    }

    @Test void aUserKnownOnlyByIdGetsTheIdentityButKeepsTheirDeactivation() {
        notInKnownUsers();
        userServiceHas(7L, true);   // user-service has not caught up, but a UserDeactivated was seen
        KnownUser known = new KnownUser(7L, KnownUserStatus.DEACTIVATED);
        when(users.findById(7L)).thenReturn(Optional.of(known));

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> service.requireActiveCustomer(CUSTOMER));

        assertEquals(OrderRejectedException.Reason.USER_DEACTIVATED, failure.getReason());
        assertSame(known, savedUser());
        assertEquals(ISSUER, known.getIssuer());
        assertEquals(ALICE, known.getSubject());
    }

    @Test void aUserStoredWithThisIdentityInTheMeantimeIsUsedAsIs() {
        notInKnownUsers();
        userServiceHas(7L, true);
        when(users.findById(7L)).thenReturn(Optional.of(new KnownUser(7L, ISSUER, ALICE, KnownUserStatus.ACTIVE)));

        assertEquals(7L, service.requireActiveCustomer(CUSTOMER));

        verify(users, never()).save(any());
    }

    @Test void aUserKnownWithAnotherIdentityIsNotOrderedAs() {
        notInKnownUsers();
        userServiceHas(7L, true);
        when(users.findById(7L)).thenReturn(Optional.of(new KnownUser(7L, ISSUER, BOB, KnownUserStatus.ACTIVE)));

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> service.requireActiveCustomer(CUSTOMER));

        assertEquals(OrderRejectedException.Reason.USER_NOT_FOUND, failure.getReason());
        verify(users, never()).save(any());
    }

    @Test void losingTheRaceToStoreTheUserUsesTheStoredRow() {
        when(users.findByIssuerAndSubject(ISSUER, ALICE))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new KnownUser(7L, ISSUER, ALICE, KnownUserStatus.ACTIVE)));
        userServiceHas(7L, true);
        when(users.findById(7L)).thenReturn(Optional.empty());
        when(users.save(any(KnownUser.class))).thenThrow(new DataIntegrityViolationException("uk_known_users_identity"));

        assertEquals(7L, service.requireActiveCustomer(CUSTOMER));
    }

    @Test void userServiceBeingDownForAnUnknownLoginIsADependencyFailure() {
        notInKnownUsers();
        DependencyUnavailableException down =
                new DependencyUnavailableException("user-service", Status.UNAVAILABLE, new RuntimeException());
        when(userService.findByIdentity(ISSUER, ALICE)).thenThrow(down);

        assertSame(down, assertThrows(DependencyUnavailableException.class,
                () -> service.requireActiveCustomer(CUSTOMER)));
        verify(users, never()).save(any());
    }

    @Test void userIdOfNeverAsksUserService() {
        notInKnownUsers();

        assertEquals(Optional.empty(), service.userIdOf(CUSTOMER));

        verifyNoInteractions(userService);
    }

    @Test void aDeactivatedKnownCustomerIsRejected() {
        when(users.findByIssuerAndSubject(ISSUER, ALICE))
                .thenReturn(Optional.of(new KnownUser(7L, ISSUER, ALICE, KnownUserStatus.DEACTIVATED)));

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> service.requireActiveCustomer(CUSTOMER));

        assertEquals(OrderRejectedException.Reason.USER_DEACTIVATED, failure.getReason());
        assertEquals("User 7 is not active", failure.getMessage());
    }

    @Test void userIdOfIsTheKnownUserEvenWhenDeactivated() {
        when(users.findByIssuerAndSubject(ISSUER, ALICE))
                .thenReturn(Optional.of(new KnownUser(7L, ISSUER, ALICE, KnownUserStatus.DEACTIVATED)));

        assertEquals(Optional.of(7L), service.userIdOf(CUSTOMER));
    }

    @Test void userIdOfAnUnknownLoginIsEmpty() {
        when(users.findByIssuerAndSubject(ISSUER, ALICE)).thenReturn(Optional.empty());

        assertEquals(Optional.empty(), service.userIdOf(CUSTOMER));
    }

    // registerUser tests (UserRegistered)

    @Test void registerUserAddsAnActiveKnownUserWithItsIdentity() {
        service.registerUser(EVENT_ID, 7L, ISSUER, ALICE, "ACTIVE");

        KnownUser user = savedUser();
        assertEquals(7L, user.getUserId());
        assertEquals(ISSUER, user.getIssuer());
        assertEquals(ALICE, user.getSubject());
        assertEquals(KnownUserStatus.ACTIVE, user.getStatus());
        assertNotNull(user.getUpdatedAt());
        assertEquals(EVENT_ID, recordedEvent().getEventId());
        assertEquals("UserRegistered", recordedEvent().getEventType());
    }

    @Test void registerUserWithADeactivatedStatusStoresThemDeactivated() {
        service.registerUser(EVENT_ID, 7L, ISSUER, ALICE, "DEACTIVATED");

        assertEquals(KnownUserStatus.DEACTIVATED, savedUser().getStatus());
    }

    @Test void registerUserWithoutAStatusCountsAsActive() {
        service.registerUser(EVENT_ID, 7L, ISSUER, ALICE, null);

        assertEquals(KnownUserStatus.ACTIVE, savedUser().getStatus());
    }

    @Test void registerUserWithAnUnknownStatusCountsAsActive() {
        service.registerUser(EVENT_ID, 7L, ISSUER, ALICE, "SUSPENDED");

        assertEquals(KnownUserStatus.ACTIVE, savedUser().getStatus());
    }

    @Test void registeringAKnownUserChangesNothing() {
        KnownUser known = new KnownUser(7L, ISSUER, ALICE, KnownUserStatus.ACTIVE);
        when(users.findById(7L)).thenReturn(Optional.of(known));

        service.registerUser(EVENT_ID, 7L, ISSUER, "someone-else", "ACTIVE");

        verify(users, never()).save(any());
        assertEquals(ALICE, known.getSubject());
        assertEquals(EVENT_ID, recordedEvent().getEventId());
    }

    @Test void registerUserAfterUserDeactivatedAddsTheIdentityButDoesNotReactivate() {
        KnownUser known = new KnownUser(7L, KnownUserStatus.DEACTIVATED);
        when(users.findById(7L)).thenReturn(Optional.of(known));

        service.registerUser(EVENT_ID, 7L, ISSUER, ALICE, "ACTIVE");

        assertSame(known, savedUser());
        assertEquals(ISSUER, known.getIssuer());
        assertEquals(ALICE, known.getSubject());
        assertEquals(KnownUserStatus.DEACTIVATED, known.getStatus());
    }

    // deactivateUser tests (UserDeactivated)

    @Test void deactivateUserDeactivatesAKnownUser() {
        KnownUser known = new KnownUser(7L, KnownUserStatus.ACTIVE);
        when(users.findById(7L)).thenReturn(Optional.of(known));

        service.deactivateUser(EVENT_ID, 7L);

        assertSame(known, savedUser());
        assertEquals(KnownUserStatus.DEACTIVATED, known.getStatus());
        assertEquals("UserDeactivated", recordedEvent().getEventType());
    }

    @Test void deactivateUserForAnUnknownUserAddsThemDeactivated() {
        when(users.findById(7L)).thenReturn(Optional.empty());

        service.deactivateUser(EVENT_ID, 7L);

        KnownUser user = savedUser();
        assertEquals(7L, user.getUserId());
        assertEquals(KnownUserStatus.DEACTIVATED, user.getStatus());
        assertFalse(user.hasIdentity());
    }

    @Test void deactivatingTwiceKeepsTheUserDeactivated() {
        KnownUser known = new KnownUser(7L, KnownUserStatus.DEACTIVATED);
        when(users.findById(7L)).thenReturn(Optional.of(known));

        service.deactivateUser(EVENT_ID, 7L);

        assertEquals(KnownUserStatus.DEACTIVATED, known.getStatus());
        assertFalse(known.deactivate());
    }

    // idempotency

    @Test void aRedeliveredUserRegisteredChangesNothing() {
        when(processedEvents.existsById(EVENT_ID)).thenReturn(true);

        service.registerUser(EVENT_ID, 7L, ISSUER, ALICE, "ACTIVE");

        verifyNoInteractions(users);
        verify(processedEvents, never()).save(any());
    }

    @Test void aRedeliveredUserDeactivatedChangesNothing() {
        when(processedEvents.existsById(EVENT_ID)).thenReturn(true);

        service.deactivateUser(EVENT_ID, 7L);

        verifyNoInteractions(users);
        verify(processedEvents, never()).save(any());
    }
}
