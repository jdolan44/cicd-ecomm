package com.fantastic.order;

import com.fantastic.order.grpc.FakeGrpcServer;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.user.grpc.v1.UserStatusValue;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * The whole service against a real Postgres. user-service and
 * inventory-service are fakes on a local port, reached through the real
 * @ImportGrpcClients stubs and channels by pointing both targets at them.
 */
@AutoConfigureMockMvc
class OrderControllerIntegrationTest extends PostgresIntegrationTestBase {
    // The second product ID is lower than the first, so reading the items back
    // in request order shows they are not ordered by ID.
    static final long USER = 7L;
    static final long FIRST_PRODUCT = 102L;
    static final long SECOND_PRODUCT = 101L;

    static final FakeGrpcServer GRPC = FakeGrpcServer.onLocalPort();

    @DynamicPropertySource
    static void grpcChannels(DynamicPropertyRegistry registry) {
        registry.add("spring.grpc.client.channel.users.target", GRPC::target);
        registry.add("spring.grpc.client.channel.inventory.target", GRPC::target);
    }

    @AfterAll
    static void stopGrpc() {
        GRPC.close();
    }

    @Autowired private MockMvc mvc;
    @Autowired private OrderRepository repository;
    @Autowired private EntityManager entityManager;

    @BeforeEach
    void reset() {
        repository.deleteAll();
        GRPC.users.reset();
        GRPC.products.reset();
        GRPC.users.withUser(USER, UserStatusValue.USER_STATUS_ACTIVE);
        GRPC.products.withProduct(FIRST_PRODUCT, 1500, false).withProduct(SECOND_PRODUCT, 250, false);
    }

    private String placeOrder() throws Exception {
        return mvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId": %d, "items": [
                                  {"productId": %d, "quantity": 2},
                                  {"productId": %d, "quantity": 1}]}"""
                                .formatted(USER, FIRST_PRODUCT, SECOND_PRODUCT)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalCents").value(3250))
                .andReturn().getResponse().getHeader("Location");
    }

    @Test
    void schemaHasAllTables() {
        List<?> tables = entityManager.createNativeQuery(
                "select table_name from information_schema.tables where table_schema = 'public'")
                .getResultList();

        assertThat(tables.stream().map(String::valueOf)).contains(
                "orders", "order_items", "outbox", "processed_events", "known_users");
    }

    @Test
    void placedOrderCanBeReadBackWithInventoryPrices() throws Exception {
        String location = placeOrder();

        mvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalCents").value(3250))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].productId").value(FIRST_PRODUCT))
                .andExpect(jsonPath("$.items[0].unitPriceCents").value(1500))
                .andExpect(jsonPath("$.items[1].productId").value(SECOND_PRODUCT))
                .andExpect(jsonPath("$.items[1].unitPriceCents").value(250));

        Number itemRows = (Number) entityManager
                .createNativeQuery("select count(*) from order_items").getSingleResult();
        assertThat(itemRows.longValue()).isEqualTo(2);
    }

    @Test
    void everyGrpcCallCarriesADeadline() throws Exception {
        placeOrder();

        assertThat(GRPC.users.lastDeadlineMillis()).isNotNull().isPositive();
        assertThat(GRPC.products.lastDeadlineMillis()).isNotNull().isPositive();
    }

    @Test
    void rejectedOrderIsNotSaved() throws Exception {
        GRPC.users.reset();
        GRPC.users.withUser(USER, UserStatusValue.USER_STATUS_DEACTIVATED);

        mvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId": %d, "items": [{"productId": %d, "quantity": 1}]}"""
                                .formatted(USER, FIRST_PRODUCT)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("USER_DEACTIVATED"));

        assertThat(repository.count()).isZero();
    }

    @Test
    void unknownOrderIs404() throws Exception {
        mvc.perform(get("/api/v1/orders/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void listFiltersByStatus() throws Exception {
        placeOrder();
        placeOrder();

        mvc.perform(get("/api/v1/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].items.length()").value(2));
        mvc.perform(get("/api/v1/orders").param("status", "PENDING"))
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/orders").param("status", "CANCELLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
