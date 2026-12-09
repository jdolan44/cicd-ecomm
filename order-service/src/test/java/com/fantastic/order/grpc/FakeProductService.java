package com.fantastic.order.grpc;

import com.fantastic.inventory.grpc.GetProductRequest;
import com.fantastic.inventory.grpc.ProductResponse;
import com.fantastic.inventory.grpc.ProductServiceGrpc;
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
 * Stands in for inventory-service, answering GetProduct the way
 * ProductGrpcService does: NOT_FOUND for an unknown product, otherwise the
 * product with its price and discontinued flag.
 */
public class FakeProductService extends ProductServiceGrpc.ProductServiceImplBase {

    private final Map<Long, ProductResponse> products = new ConcurrentHashMap<>();
    private final List<Long> requestedIds = new CopyOnWriteArrayList<>();
    private volatile Status failure;
    private volatile boolean silent;
    private volatile Long lastDeadlineMillis;

    public FakeProductService withProduct(long id, long unitPriceCents, boolean discontinued) {
        products.put(id, ProductResponse.newBuilder()
                .setId(id)
                .setName("Product " + id)
                .setUnitPriceCents(unitPriceCents)
                .setStockQuantity(10)
                .setDiscontinued(discontinued)
                .build());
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
        products.clear();
        requestedIds.clear();
        failure = null;
        silent = false;
        lastDeadlineMillis = null;
    }

    /** The product IDs asked for, in order. */
    public List<Long> requestedIds() {
        return List.copyOf(requestedIds);
    }

    /** Milliseconds the last call had left when it arrived, or null if it had no deadline. */
    public Long lastDeadlineMillis() {
        return lastDeadlineMillis;
    }

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<ProductResponse> responseObserver) {
        requestedIds.add(request.getId());
        Deadline deadline = Context.current().getDeadline();
        lastDeadlineMillis = deadline == null ? null : deadline.timeRemaining(TimeUnit.MILLISECONDS);

        if (silent) {
            return;
        }
        if (failure != null) {
            responseObserver.onError(failure.asRuntimeException());
            return;
        }
        ProductResponse product = products.get(request.getId());
        if (product == null) {
            responseObserver.onError(Status.NOT_FOUND
                    .withDescription("Product not found with id: " + request.getId())
                    .asRuntimeException());
            return;
        }
        responseObserver.onNext(product);
        responseObserver.onCompleted();
    }
}
