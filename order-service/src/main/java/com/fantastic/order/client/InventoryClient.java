package com.fantastic.order.client;

import com.fantastic.inventory.grpc.GetProductRequest;
import com.fantastic.inventory.grpc.ProductResponse;
import com.fantastic.inventory.grpc.ProductServiceGrpc;
import com.fantastic.order.config.OrderGrpcProperties;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderRejectedException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Component
public class InventoryClient {

    static final String DEPENDENCY = "inventory-service";

    private final ProductServiceGrpc.ProductServiceBlockingStub stub;
    private final Duration deadline;

    public InventoryClient(ProductServiceGrpc.ProductServiceBlockingStub stub, OrderGrpcProperties properties) {
        this.stub = stub;
        this.deadline = properties.deadline();
    }

    /**
     * @throws OrderRejectedException 
     * @throws DependencyUnavailableException 
     */
    public long currentUnitPriceCents(long productId) {
        ProductResponse product;
        try {
            product = stub.withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS)
                    .getProduct(GetProductRequest.newBuilder().setId(productId).build());
        } catch (StatusRuntimeException failure) {
            if (failure.getStatus().getCode() == Status.Code.NOT_FOUND) {
                throw OrderRejectedException.productNotFound(productId);
            }
            throw new DependencyUnavailableException(DEPENDENCY, failure.getStatus(), failure);
        }
        if (product.getDiscontinued()) {
            throw OrderRejectedException.productDiscontinued(productId);
        }
        // unit_price_cents is not optional in inventory.proto
        if (product.getUnitPriceCents() <= 0) {
            throw OrderRejectedException.productHasNoPrice(productId);
        }
        return product.getUnitPriceCents();
    }
}
