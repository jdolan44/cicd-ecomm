package com.fantastic.user.grpc;

import com.fantastic.user.exception.UserNotFoundException;
import com.fantastic.user.entity.User;
import com.fantastic.user.entity.UserStatus;
import com.fantastic.user.service.UserService;
import com.fantastic.user.grpc.v1.GetUserRequest;
import com.fantastic.user.grpc.v1.UserResponse;
import com.fantastic.user.grpc.v1.UserServiceGrpc;
import com.fantastic.user.grpc.v1.UserStatusValue;
import com.google.protobuf.Timestamp;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;

import java.time.Instant;

@GrpcService
public class UserGrpcService extends UserServiceGrpc.UserServiceImplBase
{
    private final UserService userService;

    public UserGrpcService(UserService userService)
    {
        this.userService = userService;
    }

    @Override
    public void getUser(GetUserRequest request,
                        StreamObserver<UserResponse> responseObserver)
    {
        long userId = request.getUserId();
        if (userId <= 0)
        {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("User ID must be positive")
                    .asRuntimeException());
            return;
        }

        try
        {
            User user = userService.getUserById(userId);
            UserResponse.Builder response = UserResponse.newBuilder()
                    .setId(user.getId())
                    .setUsername(user.getUsername())
                    .setEmail(user.getEmail())
                    .setStatus(toGrpcStatus(user.getStatus()))
                    .setCreatedAt(toTimestamp(user.getCreatedAt()))
                    .setUpdatedAt(toTimestamp(user.getUpdatedAt()));

            if (user.getDisplayName() != null)
            {
                response.setDisplayName(user.getDisplayName());
            }
            if (user.getDeactivatedAt() != null)
            {
                response.setDeactivatedAt(toTimestamp(user.getDeactivatedAt()));
            }

            responseObserver.onNext(response.build());
            responseObserver.onCompleted();
        }
        catch (UserNotFoundException exception)
        {
            responseObserver.onError(Status.NOT_FOUND
                    .withDescription(exception.getMessage())
                    .asRuntimeException());
        }
    }

    private UserStatusValue toGrpcStatus(UserStatus status)
    {
        return switch (status)
        {
            case ACTIVE -> UserStatusValue.USER_STATUS_ACTIVE;
            case DEACTIVATED -> UserStatusValue.USER_STATUS_DEACTIVATED;
        };
    }

    private Timestamp toTimestamp(Instant instant)
    {
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }
}
