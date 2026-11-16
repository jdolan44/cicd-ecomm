package com.fantastic.order;

import com.fantastic.order.repository.OrderRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The whole service against a real Postgres. */
@AutoConfigureMockMvc
class OrderControllerIntegrationTest extends PostgresIntegrationTestBase {
    // The second product ID sorts before the first, so reading the items back
    // in request order shows they are not ordered by ID.
    static final String USER = "00000000-0000-0000-0000-000000000007";
    static final String FIRST_PRODUCT = "00000000-0000-0000-0000-000000000102";
    static final String SECOND_PRODUCT = "00000000-0000-0000-0000-000000000101";

    @Autowired private MockMvc mvc;
    @Autowired private OrderRepository repository;
    @Autowired private EntityManager entityManager;

    @BeforeEach
    void emptyOrders() {
        repository.deleteAll();
    }

    private String placeOrder() throws Exception {
        return mvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId": "%s", "items": [
                                  {"productId": "%s", "quantity": 2, "unitPriceCents": 1500},
                                  {"productId": "%s", "quantity": 1, "unitPriceCents": 250}]}"""
                                .formatted(USER, FIRST_PRODUCT, SECOND_PRODUCT)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalCents").value(3250))
                .andReturn().getResponse().getHeader("Location");
    }

    @Test
    void schemaHasAllFiveTables() {
        List<?> tables = entityManager.createNativeQuery(
                "select table_name from information_schema.tables where table_schema = 'public'")
                .getResultList();

        assertThat(tables.stream().map(String::valueOf)).contains(
                "orders", "order_items", "outbox", "processed_events", "known_users");
    }

    @Test
    void placedOrderCanBeReadBack() throws Exception {
        String location = placeOrder();

        mvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalCents").value(3250))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].productId").value(FIRST_PRODUCT))
                .andExpect(jsonPath("$.items[1].productId").value(SECOND_PRODUCT))
                .andExpect(jsonPath("$.items[1].unitPriceCents").value(250));

        Number itemRows = (Number) entityManager
                .createNativeQuery("select count(*) from order_items").getSingleResult();
        assertThat(itemRows.longValue()).isEqualTo(2);
    }

    @Test
    void unknownOrderIs404() throws Exception {
        mvc.perform(get("/api/orders/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void listFiltersByStatus() throws Exception {
        placeOrder();
        placeOrder();

        mvc.perform(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].items.length()").value(2));
        mvc.perform(get("/api/orders").param("status", "PENDING"))
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/orders").param("status", "CANCELLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
