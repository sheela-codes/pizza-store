package com.pizzastore.service;

/**
 * The order's state does not allow this change (already started, already delivered...).
 * Becomes 409 Conflict. The code (e.g. ORDER_ALREADY_STARTED) goes into the error response.
 */
public class OrderConflictException extends RuntimeException {

    private final String code;

    public OrderConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
