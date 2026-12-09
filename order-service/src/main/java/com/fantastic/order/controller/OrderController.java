package com.fantastic.order.controller;

import com.fantastic.order.dto.OrderDTO;
import com.fantastic.order.dto.PlaceOrderItemRequest;
import com.fantastic.order.dto.PlaceOrderRequest;
import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.service.OrderLine;
import com.fantastic.order.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<OrderDTO> placeOrder(@Valid @RequestBody PlaceOrderRequest request) {
        List<OrderLine> lines = new ArrayList<>();
        for (PlaceOrderItemRequest item : request.items()) {
            lines.add(new OrderLine(item.productId(), item.quantity()));
        }

        Order order = service.placeOrder(request.userId(), lines);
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
     * order is PENDING or REJECTED. The stock is released asynchronously by
     * inventory-service once it has consumed OrderCancelled.
     */
    @PostMapping("/{id}/cancel")
    public OrderDTO cancelOrder(@PathVariable UUID id) {
        return OrderDTO.from(service.cancelOrder(id));
    }

    @GetMapping("/{id}")
    public OrderDTO getOrderById(@PathVariable UUID id) {
        return OrderDTO.from(service.getOrderById(id));
    }

    @GetMapping
    public List<OrderDTO> listOrders(@RequestParam(required = false) OrderStatus status) {
        List<OrderDTO> orders = new ArrayList<>();
        for (Order order : service.listOrders(status)) {
            orders.add(OrderDTO.from(order));
        }
        return orders;
    }
}
