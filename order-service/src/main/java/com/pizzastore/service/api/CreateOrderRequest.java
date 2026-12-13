package com.pizzastore.service.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Body of POST /orders. The Idempotency-Key comes in a header, and the server generates the order's ID.
 * Everything except the name is checked by pricing-core.
 */
public record CreateOrderRequest(
        @NotBlank(message = "name is required.")
        @Size(max = 40, message = "name can be at most 40 characters.")
        String name,
        List<LineItemRequest> items,
        List<String> promoCodes,
        String tipType,
        String tipValue) {
}
