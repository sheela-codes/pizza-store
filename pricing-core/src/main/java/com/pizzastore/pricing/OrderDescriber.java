package com.pizzastore.pricing;

import java.util.Locale;

/** Produces the written description of an order: quantity, size and toppings per line. */
public final class OrderDescriber {

    private OrderDescriber() { }

    public static String describe(Order order) {
        if (order.items().isEmpty()) {
            return "The order is empty.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < order.items().size(); i++) {
            LineItem item = order.items().get(i);
            sb.append(i + 1).append(". ").append(item.quantity()).append(" x ")
              .append(capitalize(item.size())).append(" - ")
              .append(item.toppings().isEmpty() ? "no toppings" : String.join(", ", item.toppings()))
              .append('\n');
        }
        if (!order.promoCodes().isEmpty()) {
            sb.append("Promo: ").append(String.join(", ", order.promoCodes())).append('\n');
        }
        String tip = switch (order.tip()) {
            case Tip.None n -> null;
            case Tip.Dollars d -> d.amount().toString();
            case Tip.Percent p -> p.percent().stripTrailingZeros().toPlainString() + "%";
        };
        if (tip != null) {
            sb.append("Tip: ").append(tip).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    private static String capitalize(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT);
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }
}
