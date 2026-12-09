package com.fantastic.order;

import com.fantastic.order.controller.OrderController;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.exception.DependencyUnavailableException;
import com.fantastic.order.exception.OrderConflictException;
import com.fantastic.order.exception.OrderNotFoundException;
import com.fantastic.order.exception.OrderRejectedException;
import com.fantastic.order.exception.OrderValidationException;
import com.fantastic.order.service.OrderLine;
import com.fantastic.order.service.OrderService;
import io.grpc.Status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * The HTTP contract: JSON shapes, status codes and validation, without a
 * database or gRPC (the service is mocked). PlaceOrderGrpcWebTest covers
 * POST /api/v1/orders through the real gRPC clients.
 */
@WebMvcTest(OrderController.class)
class OrderControllerWebTest {
    static final String ORDER = "00000000-0000-0000-0000-000000000042";
    static final String OTHER_ORDER = "00000000-0000-0000-0000-000000000043";
    static final UUID ORDER_ID = UUID.fromString(ORDER);
    static final long USER_ID = 7L;
    static final long PRODUCT_ID = 101L;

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
    private static String body(String userId, String productId, String quantity) {
        return """
                {"userId": %s, "items": [{"productId": %s, "quantity": %s}]}"""
                .formatted(userId, productId, quantity);
    }

    private static String validBody() {
        return body("7", "101", "2");
    }

    private ResultActions postOrder(String json) throws Exception {
        return mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test void postReturns201WithOrder() throws Exception {
        when(service.placeOrder(anyLong(), anyList())).thenReturn(order(ORDER));

        postOrder(validBody())
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/orders/" + ORDER))
                .andExpect(jsonPath("$.id").value(ORDER))
                .andExpect(jsonPath("$.userId").value(7))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalCents").value(3000))
                .andExpect(jsonPath("$.createdAt").isString())
                .andExpect(jsonPath("$.items[0].productId").value(101))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.items[0].unitPriceCents").value(1500));
    }

    @Test void postPassesTheUserAndLinesToTheService() throws Exception {
        when(service.placeOrder(anyLong(), anyList())).thenReturn(order(ORDER));

        // id, status, totalCents and prices belong to the service: a client cannot set them.
        postOrder("""
                {"id": "%s", "status": "CONFIRMED", "totalCents": 1, "userId": 7,
                 "items": [{"productId": 101, "quantity": 2, "unitPriceCents": 1}]}""".formatted(OTHER_ORDER))
                .andExpect(status().isCreated());

        verify(service).placeOrder(USER_ID, List.of(new OrderLine(PRODUCT_ID, 2)));
    }

    @Test void postIgnoresUnknownFields() throws Exception {
        when(service.placeOrder(anyLong(), anyList())).thenReturn(order(ORDER));

        postOrder(validBody().replaceFirst("\\{", "{\"note\": \"x\", "))
                .andExpect(status().isCreated());
    }

    // validation: 400 before any gRPC call

    @Test void postRejectsMissingUserId() throws Exception {
        postOrder(body("null", "101", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("userId"))
                .andExpect(jsonPath("$.errors[0].message").value("User ID is required"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsUserIdThatIsNotPositive() throws Exception {
        postOrder(body("0", "101", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("userId"))
                .andExpect(jsonPath("$.errors[0].message").value("User ID must be positive"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsUserIdThatIsNotANumber() throws Exception {
        postOrder(body("\"abc\"", "101", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Malformed request body"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsMissingProductId() throws Exception {
        postOrder(body("7", "null", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].productId"))
                .andExpect(jsonPath("$.errors[0].message").value("Product ID is required"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsProductIdThatIsNotPositive() throws Exception {
        postOrder(body("7", "-1", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].productId"))
                .andExpect(jsonPath("$.errors[0].message").value("Product ID must be positive"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsOrderWithoutItems() throws Exception {
        postOrder("""
                {"userId": 7, "items": []}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsZeroQuantity() throws Exception {
        postOrder(body("7", "101", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].quantity"))
                .andExpect(jsonPath("$.errors[0].message").value("Quantity must be at least 1"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsFractionalQuantity() throws Exception {
        postOrder(body("7", "101", "1.5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Malformed request body"));
        verifyNoInteractions(service);
    }

    @Test void postRejectsMalformedJson() throws Exception {
        postOrder("{not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Malformed request body"));
    }

    // errors from the service

    @Test void postAnswers422WhenTheOrderIsRejected() throws Exception {
        when(service.placeOrder(anyLong(), anyList()))
                .thenThrow(OrderRejectedException.productDiscontinued(PRODUCT_ID));

        postOrder(validBody())
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.reason").value("PRODUCT_DISCONTINUED"))
                .andExpect(jsonPath("$.error").value("Product 101 is discontinued"));
    }

    @Test void postAnswers503WhenADependencyIsUnavailable() throws Exception {
        when(service.placeOrder(anyLong(), anyList())).thenThrow(
                new DependencyUnavailableException("user-service", Status.DEADLINE_EXCEEDED, null));

        postOrder(validBody())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.dependency").value("user-service"))
                .andExpect(jsonPath("$.error").value("user-service did not answer in time"));
    }

    @Test void postAnswers400WhenTheTotalOverflows() throws Exception {
        when(service.placeOrder(anyLong(), anyList()))
                .thenThrow(new OrderValidationException("Order total is too large"));

        postOrder(validBody())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Order total is too large"));
    }

    // cancel

    @Test void cancelReturns200WithTheCancelledOrder() throws Exception {
        Order order = order(ORDER);
        order.confirm();
        order.cancel();
        when(service.cancelOrder(ORDER_ID)).thenReturn(order);

        mvc.perform(post("/api/v1/orders/" + ORDER + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ORDER))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test void cancelAnswers409WhenTheOrderIsNotConfirmed() throws Exception {
        when(service.cancelOrder(ORDER_ID))
                .thenThrow(OrderConflictException.cannotCancel(ORDER_ID, OrderStatus.PENDING));

        mvc.perform(post("/api/v1/orders/" + ORDER + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.error").value(
                        "Order " + ORDER + " is PENDING; only a CONFIRMED order can be cancelled"));
    }

    @Test void cancelAnswers409WhenTheOrderChangedAtTheSameTime() throws Exception {
        when(service.cancelOrder(ORDER_ID))
                .thenThrow(new ObjectOptimisticLockingFailureException(Order.class, ORDER_ID));

        mvc.perform(post("/api/v1/orders/" + ORDER + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("The order was changed at the same time; read it again and retry"));
    }

    @Test void cancelAnswers404ForAnUnknownOrder() throws Exception {
        when(service.cancelOrder(ORDER_ID)).thenThrow(new OrderNotFoundException(ORDER_ID));

        mvc.perform(post("/api/v1/orders/" + ORDER + "/cancel"))
                .andExpect(status().isNotFound());
    }

    @Test void rejectedOrderShowsItsReason() throws Exception {
        Order order = order(ORDER);
        order.reject("OUT_OF_STOCK");
        when(service.getOrderById(ORDER_ID)).thenReturn(order);

        mvc.perform(get("/api/v1/orders/" + ORDER))
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("OUT_OF_STOCK"));
    }

    // reads

    @Test void getByIdReturnsOrder() throws Exception {
        when(service.getOrderById(ORDER_ID)).thenReturn(order(ORDER));

        mvc.perform(get("/api/v1/orders/" + ORDER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ORDER));
    }

    @Test void getByIdReturns404WhenMissing() throws Exception {
        when(service.getOrderById(ORDER_ID)).thenThrow(new OrderNotFoundException(ORDER_ID));

        mvc.perform(get("/api/v1/orders/" + ORDER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Order not found with id: " + ORDER));
    }

    @Test void getByIdRejectsIdThatIsNotAUuid() throws Exception {
        mvc.perform(get("/api/v1/orders/42"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid value for 'id'"));
        verifyNoInteractions(service);
    }

    @Test void listWithoutStatusReturnsAll() throws Exception {
        when(service.listOrders(null)).thenReturn(List.of(order(ORDER), order(OTHER_ORDER)));

        mvc.perform(get("/api/v1/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].id").value(OTHER_ORDER));
    }

    @Test void listFiltersByStatus() throws Exception {
        when(service.listOrders(OrderStatus.PENDING)).thenReturn(List.of(order(ORDER)));

        mvc.perform(get("/api/v1/orders").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        verify(service).listOrders(OrderStatus.PENDING);
    }

    @Test void listRejectsUnknownStatus() throws Exception {
        mvc.perform(get("/api/v1/orders").param("status", "SHIPPED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid value for 'status'"));
        verifyNoInteractions(service);
    }
}
