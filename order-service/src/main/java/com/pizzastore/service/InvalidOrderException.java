package com.pizzastore.service;

/** The request is not a valid order (unknown topping, too many pizzas, bad tip...). Becomes 400 Bad Request. */
public class InvalidOrderException extends RuntimeException {

    public InvalidOrderException(String message) {
        super(message);
    }
}
