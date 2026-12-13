package com.pizzastore.service.api;

import java.util.List;

/** One line of an order in a response, with its prices. */
public record LineItemResponse(String size, int quantity, List<String> toppings, String unitPrice, String lineTotal) {
}
