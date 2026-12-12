package com.pizzastore.pricing;

import java.math.BigDecimal;

/** The customer's tip: none, a dollar amount, or a percentage of the bill after tax. */
public sealed interface Tip {

    Tip NONE = new None();

    record None() implements Tip { }

    record Dollars(Money amount) implements Tip { }

    /** percent is a number such as 15 for 15%. */
    record Percent(BigDecimal percent) implements Tip { }

    /** Parses "5", "5.50", "$5" as dollars and "15%" as a percentage. */
    static Tip parse(String text) {
        String t = text.trim();
        if (t.endsWith("%")) {
            try {
                return new Percent(new BigDecimal(t.substring(0, t.length() - 1).trim()));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + text + "' is not a valid percentage.");
            }
        }
        return new Dollars(Money.parseDollars(t.startsWith("$") ? t.substring(1) : t));
    }
}
