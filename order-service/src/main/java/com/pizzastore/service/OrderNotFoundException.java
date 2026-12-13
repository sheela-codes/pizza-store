package com.pizzastore.service;

import java.util.UUID;

/** No order with this ID. Becomes 404 Not Found. */
public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(UUID id) {
        super("Order " + id + " was not found.");
    }
}
