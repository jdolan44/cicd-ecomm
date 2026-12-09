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

import static org.junit.jupiter.api.Assertions.*;

/** UserClient against an in-process fake user-service. */
class UserClientTest {

    static final Duration DEADLINE = Duration.ofMillis(300);

    private FakeGrpcServer grpc;
    private UserClient client;

    @BeforeEach
    void start() {
        grpc = new FakeGrpcServer();
        client = new UserClient(UserServiceGrpc.newBlockingStub(grpc.channel()), new OrderGrpcProperties(DEADLINE));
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
        long started = System.nanoTime();

        DependencyUnavailableException failure =
                assertThrows(DependencyUnavailableException.class, () -> client.requireActiveUser(7));

        long waitedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();
        assertEquals(Status.Code.DEADLINE_EXCEEDED, statusOf(failure));
        assertEquals("user-service did not answer in time", failure.getMessage());
        assertEquals("user-service", failure.getDependency());
        assertTrue(waitedMillis >= DEADLINE.toMillis() - 50, "gave up after " + waitedMillis + " ms");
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
}
