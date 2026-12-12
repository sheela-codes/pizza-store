package com.pizzastore.pricing;

import java.util.List;

/** The full price breakdown of an order. This is the single source of truth for the total. */
public record Quote(List<LinePrice> lines,
                    Money subtotal,
                    Money discount,
                    Money tax,
                    Money tip,
                    Money total,
                    List<String> notes) {

    /** The price of one line item: the price of one pizza with its toppings, times the quantity. */
    public record LinePrice(LineItem item, Money unitPrice, Money lineTotal) { }
}
