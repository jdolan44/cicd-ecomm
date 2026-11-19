package com.fantastic.order;

import com.fantastic.order.controller.OrderController;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.service.OrderService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The HTTP contract: JSON shapes, status codes and validation, without a database. */
@WebMvcTest(OrderController.class)
class OrderControllerWebTest {
    static final String ORDER = "00000000-0000-0000-0000-000000000042";
    static final String OTHER_ORDER = "00000000-0000-0000-0000-000000000043";
    static final String USER = "00000000-0000-0000-0000-000000000007";
    static final String PRODUCT = "00000000-0000-0000-0000-000000000101";

    static final UUID ORDER_ID = UUID.fromString(ORDER);
    static final UUID USER_ID = UUID.fromString(USER);
    static final UUID PRODUCT_ID = UUID.fromString(PRODUCT);

    @Autowired MockMvc mvc;
    @MockitoBean OrderService service;

    /** An order as the service returns it: the ID is set as the database would. */
    private static Order order(String id) {
        Order order = new Order(USER_ID);
        order.addItem(PRODUCT_ID, 2, 1500L);
        ReflectionTestUtils.setField(order, "id", UUID.fromString(id));
        return order;
    }

    /** One-item order body; the arguments are raw JSON values, so pass quotes with strings. */
    private static String body(String userId, String productId, String quantity, String unitPriceCents) {
        return """
                {"userId": %s, "items": [{"productId": %s, "quantity": %s, "unitPriceCents": %s}]}"""
                .formatted(userId, productId, quantity, unitPriceCents);
    }

    private static String quoted(String value) {
        return '"' + value + '"';
    }

    private static String validBody() {
        return body(quoted(USER), quoted(PRODUCT), "2", "1500");
    }

    private ResultActions postOrder(String json) throws Exception {
        return mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test void postReturns201WithOrder() throws Exception {
        when(service.placeOrder(any(Order.class))).thenReturn(order(ORDER));

        postOrder(validBody())
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/orders/" + ORDER))
                .andExpect(jsonPath("$.id").value(ORDER))
                .andExpect(jsonPath("$.userId").value(USER))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalCents").value(3000))
                .andExpect(jsonPath("$.createdAt").isString())
                .andExpect(jsonPath("$.items[0].productId").value(PRODUCT))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.items[0].unitPriceCents").value(1500));
    }

    @Test void postIgnoresUnknownFields() throws Exception {
        when(service.placeOrder(any())).thenReturn(order(ORDER));

        postOrder(validBody().replaceFirst("\\{", "{\"note\": \"x\", "))
                .andExpect(status().isCreated());
    }

    @Test void postRejectsMissingUserId() throws Exception {
        postOrder(body("null", quoted(PRODUCT), "2", "1500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("userId"))
                .andExpect(jsonPath("$.errors[0].message").value("User ID is required"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsUserIdThatIsNotAUuid() throws Exception {
        postOrder(body("7", quoted(PRODUCT), "2", "1500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Malformed request body"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsProductIdThatIsNotAUuid() throws Exception {
        postOrder(body(quoted(USER), quoted("not-a-uuid"), "2", "1500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Malformed request body"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsOrderWithoutItems() throws Exception {
        postOrder("""
                {"userId": "%s", "items": []}""".formatted(USER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsZeroQuantity() throws Exception {
        postOrder(body(quoted(USER), quoted(PRODUCT), "0", "1500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].quantity"))
                .andExpect(jsonPath("$.errors[0].message").value("Quantity must be at least 1"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsNegativePrice() throws Exception {
        postOrder(body(quoted(USER), quoted(PRODUCT), "1", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].unitPriceCents"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsFractionalCents() throws Exception {
        postOrder(body(quoted(USER), quoted(PRODUCT), "1", "19.99"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Malformed request body"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsMalformedJson() throws Exception {
        postOrder("{not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Malformed request body"));
    }

    @Test void postPassesTheRequestedOrderToTheService() throws Exception {
        when(service.placeOrder(any(Order.class))).thenReturn(order(ORDER));

        // id, status and totalCents belong to the service: a client cannot set them.
        postOrder(validBody().replaceFirst("\\{",
                "{\"id\": \"" + OTHER_ORDER + "\", \"status\": \"CONFIRMED\", \"totalCents\": 1, "))
                .andExpect(status().isCreated());

        ArgumentCaptor<Order> placed = ArgumentCaptor.forClass(Order.class);
        verify(service).placeOrder(placed.capture());
        assertEquals(USER_ID, placed.getValue().getUserId());
        assertNull(placed.getValue().getId());
        assertEquals(OrderStatus.PENDING, placed.getValue().getStatus());
        assertEquals(3000L, placed.getValue().getTotalCents());
        assertEquals(PRODUCT_ID, placed.getValue().getItems().get(0).getProductId());
    }

    @Test void postRejectsTotalThatOverflows() throws Exception {
        postOrder(body(quoted(USER), quoted(PRODUCT), "2", "9223372036854775807"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Order total is too large"));
        verifyNoInteractions(service);
    }

    @Test void getByIdReturnsOrder() throws Exception {
        when(service.getOrderById(ORDER_ID)).thenReturn(order(ORDER));

        mvc.perform(get("/api/orders/" + ORDER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ORDER));
    }

    @Test void getByIdReturns404WhenMissing() throws Exception {
        when(service.getOrderById(ORDER_ID)).thenThrow(new OrderNotFoundException(ORDER_ID));

        mvc.perform(get("/api/orders/" + ORDER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Order not found with id: " + ORDER));
    }

    @Test void getByIdRejectsIdThatIsNotAUuid() throws Exception {
        mvc.perform(get("/api/orders/42"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid value for 'id'"));
        verifyNoInteractions(service);
    }

    @Test void listWithoutStatusReturnsAll() throws Exception {
        when(service.listOrders(null)).thenReturn(List.of(order(ORDER), order(OTHER_ORDER)));

        mvc.perform(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].id").value(OTHER_ORDER));
    }

    @Test void listFiltersByStatus() throws Exception {
        when(service.listOrders(OrderStatus.PENDING)).thenReturn(List.of(order(ORDER)));

        mvc.perform(get("/api/orders").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        verify(service).listOrders(OrderStatus.PENDING);
    }

    @Test void listRejectsUnknownStatus() throws Exception {
        mvc.perform(get("/api/orders").param("status", "SHIPPED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid value for 'status'"));
        verifyNoInteractions(service);
    }
}
