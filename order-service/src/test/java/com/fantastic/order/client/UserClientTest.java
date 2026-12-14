package com.fantastic.order.client;

import com.fantastic.order.config.OrderGrpcProperties;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.grpc.FakeGrpcServer;
import com.fantastic.user.grpc.v1.UserServiceGrpc;
import com.fantastic.user.grpc.v1.UserStatusValue;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static com.fantastic.order.TestTokens.ALICE;
import static com.fantastic.order.TestTokens.ISSUER;
import static org.junit.jupiter.api.Assertions.*;

/** UserClient against an in-process fake user-service. */
class UserClientTest {

    /**
     * Generous, so a cold JVM (gRPC/protobuf class loading on the first call, slow CI
     * runners) cannot turn an ordinary answer into DEADLINE_EXCEEDED.
     */
    static final Duration DEADLINE = Duration.ofSeconds(5);
    /** Only for the test that waits for the deadline to pass. */
    static final Duration SHORT_DEADLINE = Duration.ofMillis(300);

    private FakeGrpcServer grpc;
    private UserClient client;

    @BeforeEach
    void start() {
        grpc = new FakeGrpcServer();
        client = clientWith(DEADLINE);
    }

    private UserClient clientWith(Duration deadline) {
        return new UserClient(UserServiceGrpc.newBlockingStub(grpc.channel()), new OrderGrpcProperties(deadline));
    }

    @AfterEach
    void stop() {
        grpc.close();
    }

    private static Status.Code statusOf(DependencyUnavailableException failure) {
        return ((StatusRuntimeException) failure.getCause()).getStatus().getCode();
    }

    // success

    @Test void activeUserIsAccepted() {
        grpc.users.withUser(7, UserStatusValue.USER_STATUS_ACTIVE);

        assertDoesNotThrow(() -> client.requireActiveUser(7));

        assertEquals(List.of(7L), grpc.users.requestedIds());
    }

    @Test void everyCallCarriesTheDeadline() {
        grpc.users.withUser(7, UserStatusValue.USER_STATUS_ACTIVE);

        client.requireActiveUser(7);

        Long remaining = grpc.users.lastDeadlineMillis();
        assertNotNull(remaining, "the call reached user-service without a deadline");
        assertTrue(remaining > 0 && remaining <= DEADLINE.toMillis(), "remaining: " + remaining);
    }

    // rejections

    @Test void unknownUserIsRejected() {
        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> client.requireActiveUser(7));

        assertEquals(OrderRejectedException.Reason.USER_NOT_FOUND, failure.getReason());
        assertEquals("User 7 does not exist", failure.getMessage());
    }

    @Test void deactivatedUserIsRejected() {
        grpc.users.withUser(7, UserStatusValue.USER_STATUS_DEACTIVATED);

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> client.requireActiveUser(7));

        assertEquals(OrderRejectedException.Reason.USER_DEACTIVATED, failure.getReason());
        assertEquals("User 7 is not active", failure.getMessage());
    }

    @Test void userWithUnspecifiedStatusIsRejected() {
        grpc.users.withUser(7, UserStatusValue.USER_STATUS_UNSPECIFIED);

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> client.requireActiveUser(7));

        assertEquals(OrderRejectedException.Reason.USER_DEACTIVATED, failure.getReason());
    }

    // unavailable

    @Test
    @Timeout(5)
    void userServiceThatNeverAnswersFailsOnceTheDeadlinePasses() {
        grpc.users.neverAnswer();
        UserClient client = clientWith(SHORT_DEADLINE);
        long started = System.nanoTime();

        DependencyUnavailableException failure =
                assertThrows(DependencyUnavailableException.class, () -> client.requireActiveUser(7));

        long waitedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();
        assertEquals(Status.Code.DEADLINE_EXCEEDED, statusOf(failure));
        assertEquals("user-service did not answer in time", failure.getMessage());
        assertEquals("user-service", failure.getDependency());
        assertTrue(waitedMillis >= SHORT_DEADLINE.toMillis() - 50, "gave up after " + waitedMillis + " ms");
    }

    @Test void failingUserServiceIsUnavailable() {
        grpc.users.failWith(Status.UNAVAILABLE);

        DependencyUnavailableException failure =
                assertThrows(DependencyUnavailableException.class, () -> client.requireActiveUser(7));

        assertEquals("user-service is unavailable (UNAVAILABLE)", failure.getMessage());
    }

    @Test void internalErrorInUserServiceIsUnavailableNotARejection() {
        grpc.users.failWith(Status.INTERNAL);

        DependencyUnavailableException failure =
                assertThrows(DependencyUnavailableException.class, () -> client.requireActiveUser(7));

        assertEquals(Status.Code.INTERNAL, statusOf(failure));
    }

    @Test void stoppedUserServiceIsUnavailable() throws InterruptedException {
        grpc.stopServer();

        DependencyUnavailableException failure =
                assertThrows(DependencyUnavailableException.class, () -> client.requireActiveUser(7));

        assertEquals(Status.Code.UNAVAILABLE, statusOf(failure));
    }

    // findByIdentity

    @Test void findByIdentityReturnsTheActiveUser() {
        grpc.users.withUser(7, ISSUER, ALICE, UserStatusValue.USER_STATUS_ACTIVE);

        assertEquals(Optional.of(new UserClient.RemoteUser(7, true)), client.findByIdentity(ISSUER, ALICE));
        assertEquals(List.of(ALICE), grpc.users.requestedSubjects());
        assertEquals(List.of(), grpc.users.requestedIds());
    }

    @Test void findByIdentityCarriesTheDeadline() {
        grpc.users.withUser(7, ISSUER, ALICE, UserStatusValue.USER_STATUS_ACTIVE);

        client.findByIdentity(ISSUER, ALICE);

        Long remaining = grpc.users.lastDeadlineMillis();
        assertNotNull(remaining, "the call reached user-service without a deadline");
        assertTrue(remaining > 0 && remaining <= DEADLINE.toMillis(), "remaining: " + remaining);
    }

    @Test void findByIdentityReportsADeactivatedUserAsNotActive() {
        grpc.users.withUser(7, ISSUER, ALICE, UserStatusValue.USER_STATUS_DEACTIVATED);

        assertEquals(Optional.of(new UserClient.RemoteUser(7, false)), client.findByIdentity(ISSUER, ALICE));
    }

    @Test void findByIdentityReportsAnUnspecifiedStatusAsNotActive() {
        grpc.users.withUser(7, ISSUER, ALICE, UserStatusValue.USER_STATUS_UNSPECIFIED);

        assertEquals(Optional.of(new UserClient.RemoteUser(7, false)), client.findByIdentity(ISSUER, ALICE));
    }

    @Test void findByIdentityOfAnUnregisteredLoginIsEmpty() {
        grpc.users.withUser(7, ISSUER, ALICE, UserStatusValue.USER_STATUS_ACTIVE);

        assertEquals(Optional.empty(), client.findByIdentity(ISSUER, "someone-else"));
        assertEquals(Optional.empty(), client.findByIdentity("http://other-issuer", ALICE));
    }

    @Test void findByIdentityWhenUserServiceFailsIsUnavailable() {
        grpc.users.failWith(Status.UNAVAILABLE);

        DependencyUnavailableException failure = assertThrows(DependencyUnavailableException.class,
                () -> client.findByIdentity(ISSUER, ALICE));

        assertEquals("user-service is unavailable (UNAVAILABLE)", failure.getMessage());
        assertEquals("user-service", failure.getDependency());
    }

    @Test
    @Timeout(5)
    void findByIdentityGivesUpOnceTheDeadlinePasses() {
        grpc.users.neverAnswer();
        UserClient client = clientWith(SHORT_DEADLINE);

        DependencyUnavailableException failure = assertThrows(DependencyUnavailableException.class,
                () -> client.findByIdentity(ISSUER, ALICE));

        assertEquals(Status.Code.DEADLINE_EXCEEDED, statusOf(failure));
    }
}
