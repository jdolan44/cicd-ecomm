package com.fantastic.order.client;

import com.fantastic.order.config.OrderGrpcProperties;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.user.grpc.v1.GetUserRequest;
import com.fantastic.user.grpc.v1.UserResponse;
import com.fantastic.user.grpc.v1.UserServiceGrpc;
import com.fantastic.user.grpc.v1.UserStatusValue;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Component
public class UserClient {

    static final String DEPENDENCY = "user-service";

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
            user = stub.withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS)
                    .getUser(GetUserRequest.newBuilder().setUserId(userId).build());
        } catch (StatusRuntimeException failure) {
            if (failure.getStatus().getCode() == Status.Code.NOT_FOUND) {
                throw OrderRejectedException.userNotFound(userId);
            }
            throw new DependencyUnavailableException(DEPENDENCY, failure.getStatus(), failure);
        }
        // Anything but ACTIVE (DEACTIVATED, or a status this client does not know) may not order.
        if (user.getStatus() != UserStatusValue.USER_STATUS_ACTIVE) {
            throw OrderRejectedException.userDeactivated(userId);
        }
    }
}
