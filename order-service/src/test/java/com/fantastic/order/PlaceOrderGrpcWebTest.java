package com.fantastic.order;

import com.fantastic.inventory.grpc.ProductServiceGrpc;
import com.fantastic.order.client.InventoryClient;
import com.fantastic.order.client.UserClient;
import com.fantastic.order.config.OrderGrpcProperties;
import com.fantastic.order.config.OrderKafkaProperties;
import com.fantastic.order.config.SecurityConfig;
import com.fantastic.order.controller.OrderController;
import com.fantastic.order.entity.KnownUser;
import com.fantastic.order.entity.KnownUserStatus;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderEvent;
import com.fantastic.order.grpc.FakeGrpcServer;
import com.fantastic.order.messaging.factory.OrderEventFactory;
import com.fantastic.order.repository.KnownUserRepository;
import com.fantastic.order.repository.OrderEventRepository;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import com.fantastic.order.service.KnownUserService;
import com.fantastic.order.service.OrderService;
import com.fantastic.user.grpc.v1.UserServiceGrpc;
import com.fantastic.user.grpc.v1.UserStatusValue;
import io.grpc.Status;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionOperations;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * POST /api/v1/orders through the real KnownUserService, UserClient,
 * InventoryClient and gRPC stubs, against in-process fakes of user-service and
 * inventory-service. The user is checked against known_users; user-service is
 * asked only about a login known_users does not have. Only the database is mocked.
 */
@WebMvcTest(controllers = OrderController.class, properties = "order.grpc.deadline=300ms")
@Import({SecurityConfig.class, OrderService.class, OrderEventFactory.class, KnownUserService.class,
        InventoryClient.class, UserClient.class})
@EnableConfigurationProperties({OrderGrpcProperties.class, OrderKafkaProperties.class})
class PlaceOrderGrpcWebTest {

    static final UUID ORDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000042");

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeBackends {

        @Bean(destroyMethod = "close")
        FakeGrpcServer fakeGrpcServer() {
            return new FakeGrpcServer();
        }

        @Bean
        ProductServiceGrpc.ProductServiceBlockingStub productStub(FakeGrpcServer grpc) {
            return ProductServiceGrpc.newBlockingStub(grpc.channel());
        }

        @Bean
        UserServiceGrpc.UserServiceBlockingStub userStub(FakeGrpcServer grpc) {
            return UserServiceGrpc.newBlockingStub(grpc.channel());
        }

        /** No database here, so no transactions: the repositories are mocks. */
        @Bean
        TransactionOperations transactionOperations() {
            return TransactionOperations.withoutTransaction();
        }

        /** The MVC slice has no metrics auto-configuration, so OrderService gets a plain registry. */
        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired FakeGrpcServer grpc;
    @MockitoBean OrderRepository repository;
    @MockitoBean OrderEventRepository outbox;
    @MockitoBean ProcessedEventRepository processedEvents;
    @MockitoBean KnownUserRepository knownUsers;

    @BeforeEach
    void reset() {
        grpc.users.reset();
        grpc.products.reset();
        // Save gives the order an ID, as the database would.
        when(repository.save(any(Order.class))).thenAnswer(call -> {
            Order order = call.getArgument(0);
            ReflectionTestUtils.setField(order, "id", ORDER_ID);
            return order;
        });
    }

    private ResultActions postOrder(String json) throws Exception {
        return mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(json)
                .with(TestTokens.customer(TestTokens.ALICE)));
    }

    private ResultActions postOneItem() throws Exception {
        return postOrder("""
                {"items": [{"productId": 101, "quantity": 2}]}""");
    }

    /**
     * The token's customer is user 7 in known_users with this status, as a
     * UserRegistered would have recorded; without it, the login is unknown.
     */
    private void aKnownUser(KnownUserStatus status) {
        when(knownUsers.findByIssuerAndSubject(TestTokens.ISSUER, TestTokens.ALICE)).thenReturn(Optional.of(
                new KnownUser(7L, TestTokens.ISSUER, TestTokens.ALICE, status)));
    }

    private void anActiveUserAndAProduct() {
        aKnownUser(KnownUserStatus.ACTIVE);
        grpc.products.withProduct(101, 1500, false);
    }

    // success

    @Test void placesTheOrderWithPricesCopiedFromInventory() throws Exception {
        aKnownUser(KnownUserStatus.ACTIVE);
        grpc.products.withProduct(101, 1500, false).withProduct(102, 250, false);

        // The client's unitPriceCents is ignored: the price comes from inventory.
        postOrder("""
                {"items": [
                  {"productId": 101, "quantity": 2, "unitPriceCents": 1},
                  {"productId": 102, "quantity": 1}]}""")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/orders/" + ORDER_ID))
                .andExpect(jsonPath("$.userId").value(7))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalCents").value(3250))
                .andExpect(jsonPath("$.items[0].productId").value(101))
                .andExpect(jsonPath("$.items[0].unitPriceCents").value(1500))
                .andExpect(jsonPath("$.items[1].productId").value(102))
                .andExpect(jsonPath("$.items[1].unitPriceCents").value(250));

        assertEquals(List.of(), grpc.users.requestedIds(), "user-service was called; known_users should answer");
        assertEquals(List.of(), grpc.users.requestedSubjects(), "user-service was called; known_users should answer");
        assertEquals(List.of(101L, 102L), grpc.products.requestedIds());
        verify(repository).save(any(Order.class));
        verify(outbox).save(argThat((OrderEvent event) ->
                event.getPayload().contains("\"eventType\":\"OrderPlaced\"")
                        && event.getTopic().equals("order-events")
                        && event.getMessageKey().equals(ORDER_ID.toString())));
    }

    @Test void aProductOnSeveralLinesIsLookedUpOnce() throws Exception {
        anActiveUserAndAProduct();

        postOrder("""
                {"items": [
                  {"productId": 101, "quantity": 2},
                  {"productId": 101, "quantity": 1}]}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalCents").value(4500));

        assertEquals(List.of(101L), grpc.products.requestedIds());
    }

    // rejections: 422 with a reason, nothing saved

    @Test void loginUnknownToKnownUsersAndUserServiceIsRejected() throws Exception {
        grpc.products.withProduct(101, 1500, false);   // no user for ALICE's issuer and subject anywhere

        postOneItem()
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("USER_NOT_FOUND"))
                .andExpect(jsonPath("$.error").value("No user is registered for this login"));

        assertEquals(List.of(TestTokens.ALICE), grpc.users.requestedSubjects());
        assertEquals(List.of(), grpc.products.requestedIds());
        verify(repository, never()).save(any());
        verify(knownUsers, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void loginNotInKnownUsersButActiveInUserServiceIsPlacedAndRemembered() throws Exception {
        grpc.users.withUser(7, TestTokens.ISSUER, TestTokens.ALICE, UserStatusValue.USER_STATUS_ACTIVE);
        grpc.products.withProduct(101, 1500, false);

        postOneItem()
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(7));

        assertEquals(List.of(TestTokens.ALICE), grpc.users.requestedSubjects());
        verify(knownUsers).save(argThat((KnownUser user) -> user.getUserId() == 7L
                && TestTokens.ALICE.equals(user.getSubject())
                && user.getStatus() == KnownUserStatus.ACTIVE));
        verify(repository).save(any(Order.class));
    }

    @Test void loginNotInKnownUsersAndDeactivatedInUserServiceIsRejected() throws Exception {
        grpc.users.withUser(7, TestTokens.ISSUER, TestTokens.ALICE, UserStatusValue.USER_STATUS_DEACTIVATED);
        grpc.products.withProduct(101, 1500, false);

        postOneItem()
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("USER_DEACTIVATED"));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void userServiceBeingDownForAnUnknownLoginGives503() throws Exception {
        grpc.users.failWith(Status.UNAVAILABLE);
        grpc.products.withProduct(101, 1500, false);

        postOneItem()
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.dependency").value("user-service"));

        assertEquals(List.of(), grpc.products.requestedIds());
        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void deactivatedUserIsRejected() throws Exception {
        aKnownUser(KnownUserStatus.DEACTIVATED);
        grpc.products.withProduct(101, 1500, false);

        postOneItem()
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("USER_DEACTIVATED"))
                .andExpect(jsonPath("$.error").value("User 7 is not active"));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void unknownProductIsRejected() throws Exception {
        aKnownUser(KnownUserStatus.ACTIVE);

        postOneItem()
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("PRODUCT_NOT_FOUND"))
                .andExpect(jsonPath("$.error").value("Product 101 does not exist"));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void discontinuedProductIsRejected() throws Exception {
        aKnownUser(KnownUserStatus.ACTIVE);
        grpc.products.withProduct(101, 1500, true);

        postOneItem()
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("PRODUCT_DISCONTINUED"))
                .andExpect(jsonPath("$.error").value("Product 101 is discontinued"));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void productWithoutPriceIsRejected() throws Exception {
        aKnownUser(KnownUserStatus.ACTIVE);
        grpc.products.withProduct(101, 0, false);

        postOneItem()
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("PRODUCT_HAS_NO_PRICE"))
                .andExpect(jsonPath("$.error").value("Product 101 has no price"));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void oneBadProductRejectsTheWholeOrder() throws Exception {
        aKnownUser(KnownUserStatus.ACTIVE);
        grpc.products.withProduct(101, 1500, false).withProduct(102, 250, true);

        postOrder("""
                {"items": [
                  {"productId": 101, "quantity": 1},
                  {"productId": 102, "quantity": 1}]}""")
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("PRODUCT_DISCONTINUED"));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    // user-service is not a dependency of a known user placing an order

    @Test void userServiceBeingDownDoesNotStopAKnownUserOrdering() throws Exception {
        anActiveUserAndAProduct();
        grpc.users.failWith(Status.UNAVAILABLE);

        postOneItem().andExpect(status().isCreated());

        assertEquals(List.of(), grpc.users.requestedIds());
        assertEquals(List.of(), grpc.users.requestedSubjects());
        verify(repository).save(any(Order.class));
    }

    // inventory too slow or down: 503, nothing saved

    @Test
    @Timeout(5)
    void inventoryThatDoesNotAnswerInTimeGives503() throws Exception {
        anActiveUserAndAProduct();
        grpc.products.neverAnswer();

        postOneItem()
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.dependency").value("inventory-service"))
                .andExpect(jsonPath("$.error").value("inventory-service did not answer in time"));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test void inventoryThatIsDownGives503() throws Exception {
        anActiveUserAndAProduct();
        grpc.products.failWith(Status.UNAVAILABLE);

        postOneItem()
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.dependency").value("inventory-service"))
                .andExpect(jsonPath("$.error").value("inventory-service is unavailable (UNAVAILABLE)"));

        verify(repository, never()).save(any());
        verifyNoInteractions(outbox);
    }
}
