package com.fantastic.inventory;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.events.InventoryEventFactory;
import com.fantastic.inventory.grpc.GetProductRequest;
import com.fantastic.inventory.grpc.ListProductsRequest;
import com.fantastic.inventory.grpc.ProductServiceGrpc;
import com.fantastic.inventory.grpc.UpdateProductRequest;
import com.fantastic.inventory.repository.InventoryEventRepository;
import com.fantastic.inventory.repository.InventoryReservationRepository;
import com.fantastic.inventory.repository.ProductRepository;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ProductGrpcServiceTest {

    private final ProductRepository repository = mock(ProductRepository.class);
    private Server server;
    private ManagedChannel channel;
    private ProductServiceGrpc.ProductServiceBlockingStub stub;

    @BeforeEach
    void startServer() throws IOException {
        var productService = new ProductService(
                repository, mock(InventoryEventFactory.class), mock(InventoryEventRepository.class),
                mock(InventoryReservationRepository.class), new SimpleMeterRegistry());
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .directExecutor()
                .addService(new ProductGrpcService(productService))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        stub = ProductServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void shutDown() {
        if (channel != null) {
            channel.shutdownNow();
        }
        if (server != null) {
            server.shutdownNow();
        }
    }

    @Test
    void getProductReturnsStoredFields() {
        Product current = product(1, false);
        when(repository.findById(1L)).thenReturn(Optional.of(current));

        var result = stub.getProduct(GetProductRequest.newBuilder().setId(1).build());

        assertEquals(1L, result.getId());
        assertEquals("Keyboard", result.getName());
        assertEquals("ELECTRONICS", result.getCategory());
        assertEquals("Wired", result.getDescription());
        assertEquals(10000L, result.getUnitPriceCents());
        assertEquals(4, result.getStockQuantity());
        assertFalse(result.getDiscontinued());
    }

    @Test
    void missingProductReturnsNotFoundForLookupAndUpdate() {
        when(repository.findById(1L)).thenReturn(Optional.empty());

        var lookupError = assertThrows(StatusRuntimeException.class,
                () -> stub.getProduct(GetProductRequest.newBuilder().setId(1).build()));
        var updateError = assertThrows(StatusRuntimeException.class,
                () -> stub.updateProduct(UpdateProductRequest.newBuilder().setId(1).setStockQuantity(0).build()));

        assertEquals(Status.Code.NOT_FOUND, lookupError.getStatus().getCode());
        assertEquals(Status.Code.NOT_FOUND, updateError.getStatus().getCode());
        verify(repository, never()).save(any());
    }

    @Test
    void partialUpdatePreservesOmittedFieldsAndAppliesExplicitDefaults() {
        Product current = product(1, true);
        when(repository.findById(1L)).thenReturn(Optional.of(current));
        when(repository.save(current)).thenReturn(current);

        var result = stub.updateProduct(UpdateProductRequest.newBuilder()
                .setId(1)
                .setStockQuantity(0)
                .setDiscontinued(false)
                .build());

        assertEquals("Keyboard", result.getName());
        assertEquals("ELECTRONICS", result.getCategory());
        assertEquals("Wired", result.getDescription());
        assertEquals(10000L, result.getUnitPriceCents());
        assertEquals(0, result.getStockQuantity());
        assertFalse(result.getDiscontinued());
        verify(repository).save(current);
    }

    @Test
    void updateProductRejectsMissingId() {
        var error = assertThrows(StatusRuntimeException.class,
                () -> stub.updateProduct(UpdateProductRequest.newBuilder().setStockQuantity(0).build()));

        assertEquals(Status.Code.INVALID_ARGUMENT, error.getStatus().getCode());
        verifyNoInteractions(repository);
    }

    @Test
    void updateProductRejectsDecreaseOverHalfAndAcceptsExactlyHalf() {
        Product current = product(1, false);
        when(repository.findById(1L)).thenReturn(Optional.of(current));

        var error = assertThrows(StatusRuntimeException.class, () -> stub.updateProduct(
                UpdateProductRequest.newBuilder().setId(1).setUnitPriceCents(4999).build()));

        assertEquals(Status.Code.FAILED_PRECONDITION, error.getStatus().getCode());
        assertEquals(new BigDecimal("100.00"), current.getUnitPrice());
        verify(repository, never()).save(any());

        when(repository.save(current)).thenReturn(current);
        var result = stub.updateProduct(UpdateProductRequest.newBuilder().setId(1).setUnitPriceCents(5000).build());

        assertEquals(5000L, result.getUnitPriceCents());
        verify(repository).save(current);
    }

    @Test
    void updateProductRejectsPriceChangeOnDiscontinuedProduct() {
        Product current = product(1, true);
        when(repository.findById(1L)).thenReturn(Optional.of(current));

        var error = assertThrows(StatusRuntimeException.class, () -> stub.updateProduct(
                UpdateProductRequest.newBuilder().setId(1).setUnitPriceCents(11000).build()));

        assertEquals(Status.Code.FAILED_PRECONDITION, error.getStatus().getCode());
        verify(repository, never()).save(any());
    }

    @Test
    void listProductsStreamsProductsAccordingToDiscontinuedFilter() {
        List<Product> products = List.of(product(1, false), product(2, true));
        when(repository.findAll()).thenReturn(products);

        assertEquals(List.of(1L), streamedIds(false));
        assertEquals(List.of(1L, 2L), streamedIds(true));
    }

    private List<Long> streamedIds(boolean includeDiscontinued) {
        var results = stub.listProducts(ListProductsRequest.newBuilder()
                .setIncludeDiscontinued(includeDiscontinued)
                .build());
        List<Long> ids = new ArrayList<>();
        results.forEachRemaining(product -> ids.add(product.getId()));
        return ids;
    }

    private Product product(long id, boolean discontinued) {
        Product product = spy(new Product("Keyboard", "ELECTRONICS", "Wired", new BigDecimal("100.00"), 4));
        when(product.getId()).thenReturn(id);
        product.setDiscontinued(discontinued);
        return product;
    }
}
