package com.fantastic.order.client;

import com.fantastic.inventory.grpc.ProductServiceGrpc;
import com.fantastic.order.config.OrderGrpcProperties;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.grpc.FakeGrpcServer;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** InventoryClient against an in-process fake inventory-service. */
class InventoryClientTest {

    /**
     * Generous, so a cold JVM (gRPC/protobuf class loading on the first call, slow CI
     * runners) cannot turn an ordinary answer into DEADLINE_EXCEEDED.
     */
    static final Duration DEADLINE = Duration.ofSeconds(5);
    /** Only for the test that waits for the deadline to pass. */
    static final Duration SHORT_DEADLINE = Duration.ofMillis(300);

    private FakeGrpcServer grpc;
    private InventoryClient client;

    @BeforeEach
    void start() {
        grpc = new FakeGrpcServer();
        client = clientWith(DEADLINE);
    }

    private InventoryClient clientWith(Duration deadline) {
        return new InventoryClient(ProductServiceGrpc.newBlockingStub(grpc.channel()), new OrderGrpcProperties(deadline));
    }

    @AfterEach
    void stop() {
        grpc.close();
    }

    private static Status.Code statusOf(DependencyUnavailableException failure) {
        return ((StatusRuntimeException) failure.getCause()).getStatus().getCode();
    }

    // success

    @Test void orderableProductReturnsItsCurrentPrice() {
        grpc.products.withProduct(101, 1500, false);

        assertEquals(1500L, client.currentUnitPriceCents(101));
        assertEquals(List.of(101L), grpc.products.requestedIds());
    }

    @Test void everyCallCarriesTheDeadline() {
        grpc.products.withProduct(101, 1500, false);

        client.currentUnitPriceCents(101);

        Long remaining = grpc.products.lastDeadlineMillis();
        assertNotNull(remaining, "the call reached inventory-service without a deadline");
        assertTrue(remaining > 0 && remaining <= DEADLINE.toMillis(), "remaining: " + remaining);
    }

    @Test void oneCentIsAPrice() {
        grpc.products.withProduct(101, 1, false);

        assertEquals(1L, client.currentUnitPriceCents(101));
    }

    // rejections

    @Test void unknownProductIsRejected() {
        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> client.currentUnitPriceCents(101));

        assertEquals(OrderRejectedException.Reason.PRODUCT_NOT_FOUND, failure.getReason());
        assertEquals("Product 101 does not exist", failure.getMessage());
    }

    @Test void discontinuedProductIsRejected() {
        grpc.products.withProduct(101, 1500, true);

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> client.currentUnitPriceCents(101));

        assertEquals(OrderRejectedException.Reason.PRODUCT_DISCONTINUED, failure.getReason());
        assertEquals("Product 101 is discontinued", failure.getMessage());
    }

    @Test void productWithoutPriceIsRejected() {
        grpc.products.withProduct(101, 0, false);

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> client.currentUnitPriceCents(101));

        assertEquals(OrderRejectedException.Reason.PRODUCT_HAS_NO_PRICE, failure.getReason());
        assertEquals("Product 101 has no price", failure.getMessage());
    }

    @Test void productWithNegativePriceIsRejected() {
        grpc.products.withProduct(101, -5, false);

        OrderRejectedException failure =
                assertThrows(OrderRejectedException.class, () -> client.currentUnitPriceCents(101));

        assertEquals(OrderRejectedException.Reason.PRODUCT_HAS_NO_PRICE, failure.getReason());
    }

    // unavailable

    @Test
    @Timeout(5)
    void inventoryThatNeverAnswersFailsOnceTheDeadlinePasses() {
        grpc.products.neverAnswer();
        InventoryClient client = clientWith(SHORT_DEADLINE);
        long started = System.nanoTime();

        DependencyUnavailableException failure =
                assertThrows(DependencyUnavailableException.class, () -> client.currentUnitPriceCents(101));

        long waitedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();
        assertEquals(Status.Code.DEADLINE_EXCEEDED, statusOf(failure));
        assertEquals("inventory-service did not answer in time", failure.getMessage());
        assertEquals("inventory-service", failure.getDependency());
        assertTrue(waitedMillis >= SHORT_DEADLINE.toMillis() - 50, "gave up after " + waitedMillis + " ms");
    }

    @Test void failingInventoryIsUnavailable() {
        grpc.products.failWith(Status.UNAVAILABLE);

        DependencyUnavailableException failure = assertThrows(DependencyUnavailableException.class, () -> client.currentUnitPriceCents(101));

        assertEquals("inventory-service is unavailable (UNAVAILABLE)", failure.getMessage());
    }

    @Test void stoppedInventoryIsUnavailable() throws InterruptedException {
        grpc.stopServer();

        DependencyUnavailableException failure =
                assertThrows(DependencyUnavailableException.class, () -> client.currentUnitPriceCents(101));

        assertEquals(Status.Code.UNAVAILABLE, statusOf(failure));
    }
}
