package com.pizzastore.service.api;

import java.util.List;

/** One line of an order in a request: a size, a quantity and toppings. */
public record LineItemRequest(String size, Integer quantity, List<String> toppings) {
}
