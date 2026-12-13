package com.pizzastore.service;

import com.pizzastore.service.api.OrderResponse;

/** The result of a create: the order, and whether it was just created (201) or already existed (200). */
public record CreateResult(OrderResponse order, boolean created) {

    public static CreateResult created(OrderResponse order) {
        return new CreateResult(order, true);
    }

    public static CreateResult existing(OrderResponse order) {
        return new CreateResult(order, false);
    }
}
