package com.fantastic.order.controller;

import com.fantastic.order.entity.Order;
import com.fantastic.order.entity.OrderStatus;
import com.fantastic.order.service.OrderService;
import com.fantastic.order.dto.OrderDTO;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @GetMapping("/blah")
    public Order getBlah() {
        return null;
    }

    @PostMapping
    public ResponseEntity<OrderDTO> placeOrder(@Valid @RequestBody OrderDTO request) {
        Order order = service.placeOrder(request.toOrder());
        return ResponseEntity
                .created(URI.create("/api/orders/" + order.getId()))
                .body(OrderDTO.from(order));
    }

    @GetMapping("/{id}")
    public OrderDTO getOrderById(@PathVariable UUID id) {
        return OrderDTO.from(service.getOrderById(id));
    }

    /**
     * GET /api/orders lists every order; GET /api/orders?status=PENDING filters.
     */
    @GetMapping
    public List<OrderDTO> listOrders(@RequestParam(required = false) OrderStatus status) {
        return service.listOrders(status).stream().map(OrderDTO::from).toList();
    }
}
