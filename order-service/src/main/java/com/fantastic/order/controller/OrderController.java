package com.fantastic.order.controller;

import com.fantastic.order.dto.OrderDTO;
import com.fantastic.order.dto.OrderRequest;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.service.Customer;
import com.fantastic.order.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The customer's own orders. Who the customer is comes from the access token
 * (SecurityConfig requires the customer role), never from the request.
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<OrderDTO> placeOrder(@AuthenticationPrincipal Jwt token,
                                               @Valid @RequestBody OrderRequest request) {
        Order order = service.placeOrder(Customer.of(token), request.toOrderLines());
        URI location = ServletUriComponentsBuilder.fromCurrentRequestUri()
                .path("/{id}")
                .buildAndExpand(order.getId())
                .toUri();
        return ResponseEntity
                .created(location)
                .body(OrderDTO.from(order));
    }

    /**
     * Cancels a CONFIRMED order: 200 with the CANCELLED order; 409 if the
     * order is PENDING or REJECTED; 404 if it is not the caller's. The stock
     * is released asynchronously by inventory-service once it has consumed
     * OrderCancelled.
     */
    @PostMapping("/{id}/cancel")
    public OrderDTO cancelOrder(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return OrderDTO.from(service.cancelOrder(Customer.of(token), id));
    }

    /** 404 if there is no such order or it is not the caller's. */
    @GetMapping("/{id}")
    public OrderDTO getOrderById(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return OrderDTO.from(service.getOrderById(Customer.of(token), id));
    }

    @GetMapping
    public List<OrderDTO> listOrders(@AuthenticationPrincipal Jwt token,
                                     @RequestParam(required = false) OrderStatus status) {
        List<OrderDTO> orders = new ArrayList<>();
        for (Order order : service.listOrders(Customer.of(token), status)) {
            orders.add(OrderDTO.from(order));
        }
        return orders;
    }
}
