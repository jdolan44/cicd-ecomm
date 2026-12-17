package com.fantastic.order.grpc;

import com.fantastic.user.grpc.v1.GetUserByIdentityRequest;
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
 * NOT_FOUND for an unknown user (by ID or by identity), otherwise the user
 * with its status.
 */
public class FakeUserService extends UserServiceGrpc.UserServiceImplBase {

    private final Map<Long, UserStatusValue> users = new ConcurrentHashMap<>();
    /** "issuer subject" to user ID. */
    private final Map<String, Long> identities = new ConcurrentHashMap<>();
    private final List<Long> requestedIds = new CopyOnWriteArrayList<>();
    private final List<String> requestedSubjects = new CopyOnWriteArrayList<>();
    private volatile Status failure;
    private volatile boolean silent;
    private volatile Long lastDeadlineMillis;

    public FakeUserService withUser(long id, UserStatusValue status) {
        users.put(id, status);
        return this;
    }

    /** A user that GetUserByIdentity finds by this issuer and subject. */
    public FakeUserService withUser(long id, String issuer, String subject, UserStatusValue status) {
        users.put(id, status);
        identities.put(identityKey(issuer, subject), id);
        return this;
    }

    private static String identityKey(String issuer, String subject) {
        return issuer + " " + subject;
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
        identities.clear();
        requestedIds.clear();
        requestedSubjects.clear();
        failure = null;
        silent = false;
        lastDeadlineMillis = null;
    }

    /** The user IDs asked for with GetUser, in order. */
    public List<Long> requestedIds() {
        return List.copyOf(requestedIds);
    }

    /** The subjects asked for with GetUserByIdentity, in order. */
    public List<String> requestedSubjects() {
        return List.copyOf(requestedSubjects);
    }

    /** Milliseconds the last call had left when it arrived, or null if it had no deadline. */
    public Long lastDeadlineMillis() {
        return lastDeadlineMillis;
    }

    @Override
    public void getUser(GetUserRequest request, StreamObserver<UserResponse> responseObserver) {
        requestedIds.add(request.getUserId());
        if (!proceed(responseObserver)) {
            return;
        }
        UserStatusValue status = users.get(request.getUserId());
        if (status == null) {
            responseObserver.onError(Status.NOT_FOUND
                    .withDescription("User not found with id: " + request.getUserId())
                    .asRuntimeException());
            return;
        }
        answer(request.getUserId(), status, responseObserver);
    }

    @Override
    public void getUserByIdentity(GetUserByIdentityRequest request, StreamObserver<UserResponse> responseObserver) {
        requestedSubjects.add(request.getSubject());
        if (!proceed(responseObserver)) {
            return;
        }
        Long id = identities.get(identityKey(request.getIssuer(), request.getSubject()));
        if (id == null) {
            responseObserver.onError(Status.NOT_FOUND
                    .withDescription("No user profile is linked to this identity")
                    .asRuntimeException());
            return;
        }
        answer(id, users.get(id), responseObserver);
    }

    /** Records the deadline; false if the call is to be left unanswered or has already failed. */
    private boolean proceed(StreamObserver<UserResponse> responseObserver) {
        Deadline deadline = Context.current().getDeadline();
        lastDeadlineMillis = deadline == null ? null : deadline.timeRemaining(TimeUnit.MILLISECONDS);

        if (silent) {
            return false;
        }
        if (failure != null) {
            responseObserver.onError(failure.asRuntimeException());
            return false;
        }
        return true;
    }

    private static void answer(long id, UserStatusValue status, StreamObserver<UserResponse> responseObserver) {
        responseObserver.onNext(UserResponse.newBuilder()
                .setId(id)
                .setUsername("user" + id)
                .setStatus(status)
                .build());
        responseObserver.onCompleted();
    }
}
