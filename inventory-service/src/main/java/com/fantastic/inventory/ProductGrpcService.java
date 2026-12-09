package com.fantastic.inventory;

import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.exception.ProductNotFoundException;
import com.fantastic.inventory.exception.ProductValidationException;
import com.fantastic.inventory.grpc.GetProductRequest;
import com.fantastic.inventory.grpc.ListProductsRequest;
import com.fantastic.inventory.grpc.ProductResponse;
import com.fantastic.inventory.grpc.ProductServiceGrpc;
import com.fantastic.inventory.grpc.UpdateProductRequest;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class ProductGrpcService extends ProductServiceGrpc.ProductServiceImplBase {

    private final ProductService products;

    public ProductGrpcService(ProductService products) {
        this.products = products;
    }

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<ProductResponse> response) {
        try {
            response.onNext(toProto(products.getProductById(request.getId())));
            response.onCompleted();
        } catch (ProductNotFoundException e) {
            response.onError(Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateProduct(UpdateProductRequest request, StreamObserver<ProductResponse> response) {
        if (request.getId() <= 0) {
            response.onError(Status.INVALID_ARGUMENT.withDescription("A positive product ID is required")
                    .asRuntimeException());
            return;
        }

        try {
            Product current = products.getProductById(request.getId());
            Product updated = getUpdatedProduct(request, current);
            response.onNext(toProto(products.updateProduct(request.getId(), updated)));
            response.onCompleted();
        } catch (ProductNotFoundException e) {
            response.onError(Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        } catch (ProductValidationException e) {
            response.onError(Status.FAILED_PRECONDITION.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void listProducts(ListProductsRequest request, StreamObserver<ProductResponse> response) {
        for (var product : products.getAllProducts()) {
            if (request.getIncludeDiscontinued() || !Boolean.TRUE.equals(product.getDiscontinued())) {
                response.onNext(toProto(product));
            }
        }
        response.onCompleted();
    }

    private static Product getUpdatedProduct(UpdateProductRequest request, Product current) {
        BigDecimal unitPrice = request.hasUnitPriceCents()
                ? BigDecimal.valueOf(request.getUnitPriceCents(), 2)
                : current.getUnitPrice();
        Integer stockQuantity = request.hasStockQuantity()
                ? Integer.valueOf(request.getStockQuantity())
                : current.getStockQuantity();

        Product updated = new Product(
                request.hasName() ? request.getName() : current.getName(),
                request.hasCategory() ? request.getCategory() : current.getCategory(),
                request.hasDescription() ? request.getDescription() : current.getDescription(),
                unitPrice,
                stockQuantity);
        updated.setDiscontinued(request.hasDiscontinued()
                ? Boolean.valueOf(request.getDiscontinued())
                : current.getDiscontinued());
        return updated;
    }

    private static ProductResponse toProto(Product product) {
        ProductResponse.Builder builder = ProductResponse.newBuilder()
                .setId(product.getId())
                .setName(product.getName())
                .setUnitPriceCents(product.getUnitPrice().movePointRight(2).longValueExact())
                .setStockQuantity(product.getStockQuantity())
                .setDiscontinued(Boolean.TRUE.equals(product.getDiscontinued()));
        if (product.getCategory() != null) {
            builder.setCategory(product.getCategory());
        }
        if (product.getDescription() != null) {
            builder.setDescription(product.getDescription());
        }
        return builder.build();
    }
}
