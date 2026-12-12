package com.pizzastore.pricing;

import java.util.List;

/** One line of an order: a size, how many pizzas, and their toppings. Immutable. */
public record LineItem(String size, int quantity, List<String> toppings) {

    public LineItem {
        toppings = toppings == null ? List.of() : List.copyOf(toppings);
    }

    public LineItem withSize(String newSize) {
        return new LineItem(newSize, quantity, toppings);
    }

    public LineItem withQuantity(int newQuantity) {
        return new LineItem(size, newQuantity, toppings);
    }

    public LineItem withToppings(List<String> newToppings) {
        return new LineItem(size, quantity, newToppings);
    }
}
