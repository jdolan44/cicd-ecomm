package com.fantastic.order.grpc;

import com.fantastic.user.grpc.v1.GetUserRequest;
import com.fantastic.user.grpc.v1.UserResponse;
import com.fantastic.user.grpc.v1.UserServiceGrpc;
import com.fantastic.user.grpc.v1.UserStatusValue;
import io.grpc.Context;
import io.grpc.Deadline;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Stands in for user-service, answering the way UserGrpcService does:
 * NOT_FOUND for an unknown user, otherwise the user with its status.
 */
public class FakeUserService extends UserServiceGrpc.UserServiceImplBase {

    private final Map<Long, UserStatusValue> users = new ConcurrentHashMap<>();
    private final List<Long> requestedIds = new CopyOnWriteArrayList<>();
    private volatile Status failure;
    private volatile boolean silent;
    private volatile Long lastDeadlineMillis;

    public FakeUserService withUser(long id, UserStatusValue status) {
        users.put(id, status);
        return this;
    }

    /** Every call fails with this status. */
    public void failWith(Status status) {
        this.failure = status;
    }

    /** Calls are accepted but never answered, so only the caller's deadline ends them. */
    public void neverAnswer() {
        this.silent = true;
    }

    public void reset() {
        users.clear();
        requestedIds.clear();
        failure = null;
        silent = false;
        lastDeadlineMillis = null;
    }

    /** The user IDs asked for, in order. */
    public List<Long> requestedIds() {
        return List.copyOf(requestedIds);
    }

    /** Milliseconds the last call had left when it arrived, or null if it had no deadline. */
    public Long lastDeadlineMillis() {
        return lastDeadlineMillis;
    }

    @Override
    public void getUser(GetUserRequest request, StreamObserver<UserResponse> responseObserver) {
        requestedIds.add(request.getUserId());
        Deadline deadline = Context.current().getDeadline();
        lastDeadlineMillis = deadline == null ? null : deadline.timeRemaining(TimeUnit.MILLISECONDS);

        if (silent) {
            return;
        }
        if (failure != null) {
            responseObserver.onError(failure.asRuntimeException());
            return;
        }
        UserStatusValue status = users.get(request.getUserId());
        if (status == null) {
            responseObserver.onError(Status.NOT_FOUND
                    .withDescription("User not found with id: " + request.getUserId())
                    .asRuntimeException());
            return;
        }
        responseObserver.onNext(UserResponse.newBuilder()
                .setId(request.getUserId())
                .setUsername("user" + request.getUserId())
                .setStatus(status)
                .build());
        responseObserver.onCompleted();
    }
}
