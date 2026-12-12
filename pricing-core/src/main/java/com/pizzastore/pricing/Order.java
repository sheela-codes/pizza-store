package com.pizzastore.pricing;

import java.util.List;

/**
 * Everything the customer chose: line items, promo codes and a tip.
 * It never contains a total: totals are always computed by the PricingEngine.
 */
public record Order(List<LineItem> items, List<String> promoCodes, Tip tip) {

    public Order {
        items = items == null ? List.of() : List.copyOf(items);
        promoCodes = promoCodes == null ? List.of() : List.copyOf(promoCodes);
        tip = tip == null ? Tip.NONE : tip;
    }

    public static Order empty() {
        return new Order(List.of(), List.of(), Tip.NONE);
    }

    public int totalPizzas() {
        return items.stream().mapToInt(LineItem::quantity).sum();
    }
}
