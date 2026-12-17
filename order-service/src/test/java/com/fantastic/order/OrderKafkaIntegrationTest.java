package com.fantastic.order;

import com.fantastic.order.entity.KnownUser;
import com.fantastic.order.entity.KnownUserStatus;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.entity.OrderEvent;
import com.fantastic.order.grpc.FakeGrpcServer;
import com.fantastic.order.repository.KnownUserRepository;
import com.fantastic.order.repository.OrderRepository;
import com.fantastic.order.repository.OrderEventRepository;
import com.fantastic.order.repository.ProcessedEventRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The order life cycle over real Kafka: OrderPlaced and OrderCancelled leave
 * through the outbox and the relay; inventory and user events, sent here the
 * way inventory-service and user-service send them, move orders and
 * known_users along, once per eventId.
 */
@AutoConfigureMockMvc
class OrderKafkaIntegrationTest extends PostgresIntegrationTestBase {

    static final long USER = 7L;
    static final long PRODUCT = 101L;
    static final Duration WAIT = Duration.ofSeconds(30);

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
    @Autowired private JsonMapper json;
    @Autowired private OrderRepository orders;
    @Autowired private OrderEventRepository outbox;
    @Autowired private ProcessedEventRepository processed;
    @Autowired private KnownUserRepository knownUsers;

    private KafkaConsumer<String, String> orderEvents;
    private KafkaProducer<String, String> producer;

    @BeforeEach
    void setUp() {
        knownUsers.save(new KnownUser(USER, TestTokens.ISSUER, TestTokens.ALICE, KnownUserStatus.ACTIVE));
        GRPC.users.reset();
        GRPC.products.reset();
        GRPC.products.withProduct(PRODUCT, 1500, false);

        // A fresh group reads order-events from the start; each test looks only at its own order's key.
        orderEvents = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
        orderEvents.subscribe(List.of("order-events"));
        producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    @AfterEach
    void tearDown() {
        orderEvents.close();
        producer.close();
    }

    // helpers

    private UUID placeOrder() throws Exception {
        String body = mvc.perform(post("/api/v1/orders")
                        .with(TestTokens.customer(TestTokens.ALICE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items": [{"productId": %d, "quantity": 2}]}""".formatted(PRODUCT)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asString());
    }

    private void send(String topic, Object key, String event) throws Exception {
        producer.send(new ProducerRecord<>(topic, key.toString(), event)).get(10, TimeUnit.SECONDS);
    }

    private static String envelope(UUID eventId, String eventType, String payload) {
        return """
                {"eventId": "%s", "eventType": "%s", "eventVersion": 1,
                 "occurredAt": "%s", "payload": %s}""".formatted(eventId, eventType, Instant.now(), payload);
    }

    private static String inventoryReserved(UUID eventId, UUID orderId) {
        return envelope(eventId, "InventoryReserved", """
                {"orderId": "%s", "reservationId": "%s", "items": [{"productId": %d, "quantity": 2}]}"""
                .formatted(orderId, UUID.randomUUID(), PRODUCT));
    }

    private static String reservationFailed(UUID eventId, UUID orderId) {
        return envelope(eventId, "InventoryReservationFailed", """
                {"orderId": "%s", "reason": "OUT_OF_STOCK", "productIds": [%d]}""".formatted(orderId, PRODUCT));
    }

    private static <T> T await(String what, Supplier<Optional<T>> check) throws InterruptedException {
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (System.nanoTime() < deadline) {
            Optional<T> result = check.get();
            if (result.isPresent()) {
                return result.get();
            }
            Thread.sleep(100);
        }
        return fail("Timed out waiting for " + what);
    }

    private void awaitHandled(UUID eventId) throws InterruptedException {
        await("event " + eventId + " to be handled",
                () -> processed.existsById(eventId) ? Optional.of(true) : Optional.empty());
    }

    private OrderStatus statusOf(UUID orderId) {
        return orders.findById(orderId).map(Order::getStatus).orElseThrow();
    }

    private void awaitStatus(UUID orderId, OrderStatus expected) throws InterruptedException {
        await("order " + orderId + " to be " + expected,
                () -> statusOf(orderId) == expected ? Optional.of(true) : Optional.empty());
    }

    /** The next event of this type for this order on order-events. */
    private ConsumerRecord<String, String> nextOrderEvent(UUID orderId, String eventType) throws InterruptedException {
        return await(eventType + " for " + orderId, () -> {
            for (ConsumerRecord<String, String> record : orderEvents.poll(Duration.ofMillis(200))) {
                if (record.key().equals(orderId.toString())
                        && eventType.equals(json.readTree(record.value()).get("eventType").asString())) {
                    return Optional.of(record);
                }
            }
            return Optional.empty();
        });
    }

    private List<OrderEvent> outboxRowsFor(UUID orderId, String eventType) {
        return outbox.findAll().stream()
                .filter(event -> event.getMessageKey().equals(orderId.toString()))
                .filter(event -> eventType.equals(json.readTree(event.getPayload()).get("eventType").asString()))
                .toList();
    }

    // tests

    @Test
    void placingAnOrderPublishesOrderPlacedThroughTheOutbox() throws Exception {
        UUID orderId = placeOrder();

        ConsumerRecord<String, String> record = nextOrderEvent(orderId, "OrderPlaced");

        assertThat(record.key()).isEqualTo(orderId.toString());
        JsonNode event = json.readTree(record.value());
        assertThat(event.get("eventVersion").asInt()).isEqualTo(1);
        JsonNode payload = event.get("payload");
        assertThat(payload.get("orderId").asString()).isEqualTo(orderId.toString());
        assertThat(payload.get("userId").asLong()).isEqualTo(USER);
        assertThat(payload.get("totalCents").asLong()).isEqualTo(3000);
        assertThat(payload.get("items").get(0).get("unitPriceCents").asLong()).isEqualTo(1500);

        List<OrderEvent> rows = outboxRowsFor(orderId, "OrderPlaced");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getEventId().toString()).isEqualTo(event.get("eventId").asString());
        await("the outbox row to be marked published", () ->
                outboxRowsFor(orderId, "OrderPlaced").get(0).getPublishedAt() != null
                        ? Optional.of(true) : Optional.empty());
    }

    @Test
    void inventoryReservedConfirmsTheOrderOnceEvenWhenDeliveredTwice() throws Exception {
        UUID orderId = placeOrder();
        UUID reserved = UUID.randomUUID();

        send("inventory-events", orderId, inventoryReserved(reserved, orderId));
        send("inventory-events", orderId, inventoryReserved(reserved, orderId));
        // A late, contradicting outcome on the same partition, after the duplicate.
        UUID lateFailure = UUID.randomUUID();
        send("inventory-events", orderId, reservationFailed(lateFailure, orderId));
        awaitHandled(lateFailure);

        assertThat(processed.existsById(reserved)).isTrue();
        Order order = orders.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getRejectionReason()).isNull();
        assertThat(order.getVersion()).isEqualTo(1);   // changed exactly once
    }

    @Test
    void reservationFailedRejectsTheOrderWithItsReason() throws Exception {
        UUID orderId = placeOrder();

        send("inventory-events", orderId, reservationFailed(UUID.randomUUID(), orderId));

        awaitStatus(orderId, OrderStatus.REJECTED);
        assertThat(orders.findById(orderId).orElseThrow().getRejectionReason()).isEqualTo("OUT_OF_STOCK");
    }

    @Test
    void cancellingAConfirmedOrderPublishesOrderCancelledOnce() throws Exception {
        UUID orderId = placeOrder();
        send("inventory-events", orderId, inventoryReserved(UUID.randomUUID(), orderId));
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        mvc.perform(post("/api/v1/orders/" + orderId + "/cancel").with(TestTokens.customer(TestTokens.ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        // Retrying the cancellation is harmless: no second event.
        mvc.perform(post("/api/v1/orders/" + orderId + "/cancel").with(TestTokens.customer(TestTokens.ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        ConsumerRecord<String, String> record = nextOrderEvent(orderId, "OrderCancelled");
        assertThat(record.key()).isEqualTo(orderId.toString());
        assertThat(json.readTree(record.value()).get("payload").get("orderId").asString())
                .isEqualTo(orderId.toString());
        assertThat(outboxRowsFor(orderId, "OrderCancelled")).hasSize(1);

        // inventory-service answers with InventoryReleased; the order stays CANCELLED.
        UUID released = UUID.randomUUID();
        send("inventory-events", orderId, envelope(released, "InventoryReleased", """
                {"orderId": "%s", "reservationId": "%s"}""".formatted(orderId, UUID.randomUUID())));
        awaitHandled(released);
        assertThat(statusOf(orderId)).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void aPendingOrderCannotBeCancelled() throws Exception {
        UUID orderId = placeOrder();

        mvc.perform(post("/api/v1/orders/" + orderId + "/cancel").with(TestTokens.customer(TestTokens.ALICE)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(statusOf(orderId)).isEqualTo(OrderStatus.PENDING);
        assertThat(outboxRowsFor(orderId, "OrderCancelled")).isEmpty();
    }

    @Test
    void userEventsKeepKnownUsersUpToDate() throws Exception {
        long userId = ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE);
        String subject = UUID.randomUUID().toString();
        String registration = """
                {"userId": %d, "issuer": "%s", "subject": "%s", "status": "ACTIVE"}"""
                .formatted(userId, TestTokens.ISSUER, subject);
        UUID registered = UUID.randomUUID();

        send("user-events", userId, envelope(registered, "UserRegistered", registration));
        awaitHandled(registered);
        assertThat(knownUsers.findById(userId)).map(KnownUser::getStatus).contains(KnownUserStatus.ACTIVE);
        assertThat(knownUsers.findByIssuerAndSubject(TestTokens.ISSUER, subject))
                .map(KnownUser::getUserId).contains(userId);

        UUID deactivated = UUID.randomUUID();
        send("user-events", userId, envelope(deactivated, "UserDeactivated", """
                {"userId": %d}""".formatted(userId)));
        awaitHandled(deactivated);
        assertThat(knownUsers.findById(userId)).map(KnownUser::getStatus).contains(KnownUserStatus.DEACTIVATED);

        // The registration delivered again must not reactivate the user.
        send("user-events", userId, envelope(registered, "UserRegistered", registration));
        UUID sentinel = UUID.randomUUID();
        send("user-events", userId, envelope(sentinel, "UserDeactivated", """
                {"userId": %d}""".formatted(userId)));
        awaitHandled(sentinel);
        assertThat(knownUsers.findById(userId)).map(KnownUser::getStatus).contains(KnownUserStatus.DEACTIVATED);
    }

    @Test
    void onlyUsersKnownFromUserEventsMayOrder() throws Exception {
        long userId = ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE);
        String subject = UUID.randomUUID().toString();
        String order = """
                {"items": [{"productId": %d, "quantity": 1}]}""".formatted(PRODUCT);

        // Not registered yet, here or in (the fake) user-service: unknown, even though nothing is wrong with the order.
        mvc.perform(post("/api/v1/orders").with(TestTokens.customer(subject))
                        .contentType(MediaType.APPLICATION_JSON).content(order))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("USER_NOT_FOUND"));

        UUID registered = UUID.randomUUID();
        send("user-events", userId, envelope(registered, "UserRegistered", """
                {"userId": %d, "issuer": "%s", "subject": "%s", "status": "ACTIVE"}"""
                .formatted(userId, TestTokens.ISSUER, subject)));
        awaitHandled(registered);
        mvc.perform(post("/api/v1/orders").with(TestTokens.customer(subject))
                        .contentType(MediaType.APPLICATION_JSON).content(order))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(userId));

        UUID deactivated = UUID.randomUUID();
        send("user-events", userId, envelope(deactivated, "UserDeactivated", """
                {"userId": %d}""".formatted(userId)));
        awaitHandled(deactivated);
        mvc.perform(post("/api/v1/orders").with(TestTokens.customer(subject))
                        .contentType(MediaType.APPLICATION_JSON).content(order))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("USER_DEACTIVATED"));

        // Only the order placed before UserRegistered had to ask user-service.
        assertThat(GRPC.users.requestedIds()).isEmpty();
        assertThat(GRPC.users.requestedSubjects()).containsExactly(subject);
    }
}
