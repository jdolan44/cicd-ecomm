package com.fantastic.order.client;

import com.fantastic.order.config.OrderGrpcProperties;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.user.grpc.v1.GetUserByIdentityRequest;
import com.fantastic.user.grpc.v1.GetUserRequest;
import com.fantastic.user.grpc.v1.UserResponse;
import com.fantastic.user.grpc.v1.UserServiceGrpc;
import com.fantastic.user.grpc.v1.UserStatusValue;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Component
public class UserClient {

    static final String DEPENDENCY = "user-service";

    /** A user as user-service reports them: the ID and whether they may order. */
    public record RemoteUser(long userId, boolean active) {
    }

    private final UserServiceGrpc.UserServiceBlockingStub stub;
    private final Duration deadline;

    public UserClient(UserServiceGrpc.UserServiceBlockingStub stub, OrderGrpcProperties properties) {
        this.stub = stub;
        this.deadline = properties.deadline();
    }

    /**
     * @throws OrderRejectedException
     * @throws DependencyUnavailableException
     */
    public void requireActiveUser(long userId) {
        UserResponse user;
        try {
            user = deadlined().getUser(GetUserRequest.newBuilder().setUserId(userId).build());
        } catch (StatusRuntimeException failure) {
            if (failure.getStatus().getCode() == Status.Code.NOT_FOUND) {
                throw OrderRejectedException.userNotFound(userId);
            }
            throw new DependencyUnavailableException(DEPENDENCY, failure.getStatus(), failure);
        }
        if (!isActive(user)) {
            throw OrderRejectedException.userDeactivated(userId);
        }
    }

    /**
     * Asks user-service which user, if any, is registered for a token's
     * Keycloak identity (issuer and subject).
     *
     * @return empty if user-service has no user for that identity
     * @throws DependencyUnavailableException if user-service fails or does not answer in time
     */
    public Optional<RemoteUser> findByIdentity(String issuer, String subject) {
        UserResponse user;
        try {
            user = deadlined().getUserByIdentity(GetUserByIdentityRequest.newBuilder()
                    .setIssuer(issuer)
                    .setSubject(subject)
                    .build());
        } catch (StatusRuntimeException failure) {
            if (failure.getStatus().getCode() == Status.Code.NOT_FOUND) {
                return Optional.empty();
            }
            throw new DependencyUnavailableException(DEPENDENCY, failure.getStatus(), failure);
        }
        return Optional.of(new RemoteUser(user.getId(), isActive(user)));
    }

    private UserServiceGrpc.UserServiceBlockingStub deadlined() {
        return stub.withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Anything but ACTIVE (DEACTIVATED, or a status this client does not know) may not order. */
    private static boolean isActive(UserResponse user) {
        return user.getStatus() == UserStatusValue.USER_STATUS_ACTIVE;
    }
}
