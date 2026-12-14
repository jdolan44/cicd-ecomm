package com.fantastic.order;

import com.fantastic.order.entity.KnownUser;
import com.fantastic.order.entity.KnownUserStatus;
import com.fantastic.order.entity.Order;
import com.fantastic.order.grpc.FakeGrpcServer;
import com.fantastic.order.repository.KnownUserRepository;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.user.grpc.v1.UserStatusValue;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static com.fantastic.order.TestTokens.ALICE;
import static com.fantastic.order.TestTokens.BOB;
import static com.fantastic.order.TestTokens.ISSUER;
import static com.fantastic.order.TestTokens.customer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * The whole service against a real Postgres. Users come from known_users,
 * seeded directly. user-service and inventory-service are fakes on a local
 * port, reached through the real @ImportGrpcClients stubs and channels by
 * pointing both targets at them; user-service is called only for a login
 * known_users does not have.
 * Requests carry tokens for ALICE (user 7) or BOB (user 8).
 */
@AutoConfigureMockMvc
@AutoConfigureMetrics   // test contexts turn metrics export off, which removes /actuator/prometheus
class OrderControllerIntegrationTest extends PostgresIntegrationTestBase {
    // The second product ID is lower than the first, so reading the items back
    // in request order shows they are not ordered by ID.
    static final long USER = 7L;
    static final long OTHER_USER = 8L;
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
    @Autowired private KnownUserRepository knownUsers;
    @Autowired private EntityManager entityManager;

    @BeforeEach
    void reset() {
        repository.deleteAll();
        knownUsers.deleteAll();
        knownUsers.save(new KnownUser(USER, ISSUER, ALICE, KnownUserStatus.ACTIVE));
        knownUsers.save(new KnownUser(OTHER_USER, ISSUER, BOB, KnownUserStatus.ACTIVE));
        GRPC.users.reset();
        GRPC.products.reset();
        GRPC.products.withProduct(FIRST_PRODUCT, 1500, false).withProduct(SECOND_PRODUCT, 250, false);
    }

    /** ALICE places a two-item order; returns its Location. */
    private String placeOrder() throws Exception {
        return mvc.perform(post("/api/v1/orders")
                        .with(customer(ALICE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items": [
                                  {"productId": %d, "quantity": 2},
                                  {"productId": %d, "quantity": 1}]}"""
                                .formatted(FIRST_PRODUCT, SECOND_PRODUCT)))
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

        mvc.perform(get(location).with(customer(ALICE)))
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
    void theOrderBelongsToTheTokensUserWhateverTheBodySays() throws Exception {
        mvc.perform(post("/api/v1/orders")
                        .with(customer(ALICE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId": %d, "items": [{"productId": %d, "quantity": 1}]}"""
                                .formatted(OTHER_USER, FIRST_PRODUCT)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(USER));

        assertThat(repository.findAll()).extracting(Order::getUserId).containsExactly(USER);
    }

    @Test
    void anotherCustomersOrderIsNotFoundAndCannotBeCancelled() throws Exception {
        String location = placeOrder();
        UUID id = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));

        mvc.perform(get(location).with(customer(BOB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Order not found with id: " + id));
        mvc.perform(post(location + "/cancel").with(customer(BOB)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/orders").with(customer(BOB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Still there, unchanged, for its owner.
        mvc.perform(get(location).with(customer(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void aLoginUnknownHereAndToUserServiceCannotOrder() throws Exception {
        mvc.perform(post("/api/v1/orders")
                        .with(customer("not-registered"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items": [{"productId": %d, "quantity": 1}]}""".formatted(FIRST_PRODUCT)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("USER_NOT_FOUND"));

        assertThat(repository.count()).isZero();
        assertThat(GRPC.users.requestedSubjects()).containsExactly("not-registered");
        assertThat(knownUsers.findByIssuerAndSubject(ISSUER, "not-registered")).isEmpty();
    }

    @Test
    void aLoginNotYetInKnownUsersIsValidatedWithUserServiceAndRemembered() throws Exception {
        long newUser = 9L;
        String subject = "registered-but-not-yet-seen";
        GRPC.users.withUser(newUser, ISSUER, subject, UserStatusValue.USER_STATUS_ACTIVE);
        String order = """
                {"items": [{"productId": %d, "quantity": 1}]}""".formatted(FIRST_PRODUCT);

        mvc.perform(post("/api/v1/orders").with(customer(subject))
                        .contentType(MediaType.APPLICATION_JSON).content(order))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(newUser));

        assertThat(knownUsers.findByIssuerAndSubject(ISSUER, subject))
                .map(KnownUser::getUserId).contains(newUser);

        // The second order is answered by known_users alone.
        mvc.perform(post("/api/v1/orders").with(customer(subject))
                        .contentType(MediaType.APPLICATION_JSON).content(order))
                .andExpect(status().isCreated());
        assertThat(GRPC.users.requestedSubjects()).containsExactly(subject);
    }

    @Test
    void everyGrpcCallCarriesADeadline() throws Exception {
        placeOrder();

        assertThat(GRPC.products.lastDeadlineMillis()).isNotNull().isPositive();
    }

    @Test
    void aKnownUserIsCheckedAgainstKnownUsersNotUserService() throws Exception {
        placeOrder();

        assertThat(GRPC.users.requestedIds()).isEmpty();
        assertThat(GRPC.users.requestedSubjects()).isEmpty();
    }

    @Test
    void rejectedOrderIsNotSaved() throws Exception {
        knownUsers.save(new KnownUser(USER, ISSUER, ALICE, KnownUserStatus.DEACTIVATED));

        mvc.perform(post("/api/v1/orders")
                        .with(customer(ALICE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items": [{"productId": %d, "quantity": 1}]}""".formatted(FIRST_PRODUCT)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("USER_DEACTIVATED"));

        assertThat(repository.count()).isZero();
    }

    @Test
    void unknownOrderIs404() throws Exception {
        mvc.perform(get("/api/v1/orders/" + UUID.randomUUID()).with(customer(ALICE)))
                .andExpect(status().isNotFound());
    }

    @Test
    void withoutATokenNothingIsServed() throws Exception {
        mvc.perform(get("/api/v1/orders"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void healthAndPrometheusNeedNoToken() throws Exception {
        // Health may be DOWN (503) here; it only must not be refused for want of a token.
        int health = mvc.perform(get("/actuator/health")).andReturn().getResponse().getStatus();
        assertThat(health).isNotIn(401, 403);
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk());
    }

    @Test
    void listFiltersByStatus() throws Exception {
        placeOrder();
        placeOrder();

        mvc.perform(get("/api/v1/orders").with(customer(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].items.length()").value(2));
        mvc.perform(get("/api/v1/orders").param("status", "PENDING").with(customer(ALICE)))
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/orders").param("status", "CANCELLED").with(customer(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
