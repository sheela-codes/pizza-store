package com.pizzastore.service.api;

/** Every error response: a code for programs and a message that can be shown to the customer. */
public record ErrorResponse(String error, String message) {
}
