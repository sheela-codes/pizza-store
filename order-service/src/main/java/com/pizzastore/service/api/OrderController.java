package com.pizzastore.service.api;

import com.pizzastore.service.CreateResult;
import com.pizzastore.service.InvalidOrderException;
import com.pizzastore.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/** The HTTP API. No business logic: it calls OrderService and picks the status code. */
@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    /** 201 Created with a Location header for a new order; 200 OK with the existing order for a retry. */
    @PostMapping
    public ResponseEntity<OrderResponse> create(
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        CreateResult result = orders.create(parseIdempotencyKey(idempotencyKey), request);
        if (result.created()) {
            return ResponseEntity.created(URI.create("/orders/" + result.order().id())).body(result.order());
        }
        return ResponseEntity.ok(result.order());
    }

    /**
     * Restaurant side: the latest 100 orders, newest first. Optional filter, one or more statuses:
     * /orders?status=NOT_STARTED or /orders?status=NOT_STARTED,STARTED,READY_FOR_PICKUP
     */
    @GetMapping
    public List<OrderResponse> list(@RequestParam(name = "status", required = false) List<String> status) {
        return orders.list(status);
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable UUID id) {
        return orders.get(id);
    }

    @PutMapping("/{id}")
    public OrderResponse update(@PathVariable UUID id, @RequestBody UpdateOrderRequest request) {
        return orders.update(id, request);
    }

    /** Cancels the order (it is kept, with status CANCELLED). */
    @DeleteMapping("/{id}")
    public OrderResponse cancel(@PathVariable UUID id) {
        return orders.cancel(id);
    }

    /** The restaurant side: moves the order one status forward. */
    @PostMapping("/{id}/advance")
    public OrderResponse advance(@PathVariable UUID id) {
        return orders.advance(id);
    }

    /** Read as text and parsed here, so a missing or malformed key gets our own clear message. */
    private static UUID parseIdempotencyKey(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidOrderException("The Idempotency-Key header is required: a UUID that you send again, unchanged, when you retry.");
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new InvalidOrderException("The Idempotency-Key header must be a UUID, but was '" + value + "'.");
        }
    }
}
