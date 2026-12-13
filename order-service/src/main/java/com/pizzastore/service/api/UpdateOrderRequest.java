package com.pizzastore.service.api;

import java.util.List;

/**
 * Body of PUT /orders/{id}. Replaces the items, promo codes and tip; anything left out is cleared.
 * There is no name: it cannot change, and unknown fields are rejected (400), so sending one fails.
 * No Idempotency-Key is needed: repeating the same replace gives the same result.
 */
public record UpdateOrderRequest(
        List<LineItemRequest> items,
        List<String> promoCodes,
        String tipType,
        String tipValue) {
}
