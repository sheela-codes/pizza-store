package com.pizzastore.service.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The order as returned by every endpoint. Money is a decimal string with two decimals, e.g. "36.98". */
public record OrderResponse(
        UUID id,
        String name,
        String status,
        List<LineItemResponse> items,
        List<String> promoCodes,
        String subtotal,
        String discount,
        String tax,
        String tip,
        String total,
        Instant createdAt,
        Instant updatedAt) {
}
