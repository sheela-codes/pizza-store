package com.pizzastore.pricing;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The menu as data: sizes and their base prices, topping categories and their rates,
 * and which category each topping belongs to. Adding a size, topping or category is a
 * new entry here; the pricing engine does not change.
 */
public final class Menu {

    private final Map<String, Money> sizePrices;          // "large" -> $12.00
    private final Map<String, BigDecimal> categoryRates;  // "premium" -> 0.11
    private final Map<String, String> toppingCategories;  // "bacon" -> "premium"

    public Menu(Map<String, Money> sizePrices,
                Map<String, BigDecimal> categoryRates,
                Map<String, String> toppingCategories) {
        this.sizePrices = normalizeKeys(sizePrices);
        this.categoryRates = normalizeKeys(categoryRates);
        this.toppingCategories = normalizeKeys(toppingCategories);
        for (var entry : this.toppingCategories.entrySet()) {
            if (!this.categoryRates.containsKey(normalize(entry.getValue()))) {
                throw new IllegalArgumentException("Topping '" + entry.getKey()
                        + "' has unknown category '" + entry.getValue() + "'.");
            }
        }
    }

    /** The restaurant's menu from the brief. */
    public static Menu standard() {
        Map<String, Money> sizes = new LinkedHashMap<>();
        sizes.put("small", Money.ofCents(500));
        sizes.put("medium", Money.ofCents(700));
        sizes.put("large", Money.ofCents(1200));

        Map<String, BigDecimal> categories = new LinkedHashMap<>();
        categories.put("basic", new BigDecimal("0.08"));
        categories.put("premium", new BigDecimal("0.11"));

        Map<String, String> toppings = new LinkedHashMap<>();
        for (String t : new String[] {"pepperoni", "sausage", "extra cheese", "onions",
                "black olives", "green peppers"}) {
            toppings.put(t, "basic");
        }
        for (String t : new String[] {"bacon", "chicken", "garlic", "artichoke hearts",
                "sun-dried tomatoes", "pineapple"}) {
            toppings.put(t, "premium");
        }
        return new Menu(sizes, categories, toppings);
    }

    public Money basePrice(String size) {
        Money price = sizePrices.get(normalize(size));
        if (price == null) {
            throw new IllegalArgumentException("Unknown size '" + size + "'. Choose one of: "
                    + String.join(", ", sizePrices.keySet()) + ".");
        }
        return price;
    }

    public BigDecimal toppingRate(String topping) {
        String category = toppingCategories.get(normalize(topping));
        if (category == null) {
            throw new IllegalArgumentException("Unknown topping '" + topping + "'. Choose from: "
                    + String.join(", ", toppingCategories.keySet()) + ".");
        }
        return categoryRates.get(normalize(category));
    }

    public boolean hasSize(String size) {
        return sizePrices.containsKey(normalize(size));
    }

    public boolean hasTopping(String topping) {
        return toppingCategories.containsKey(normalize(topping));
    }

    public Map<String, Money> sizes() {
        return sizePrices;
    }

    public Map<String, String> toppings() {
        return toppingCategories;
    }

    static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    private static <V> Map<String, V> normalizeKeys(Map<String, V> map) {
        Map<String, V> copy = new LinkedHashMap<>();
        map.forEach((k, v) -> copy.put(normalize(k), v));
        return Collections.unmodifiableMap(copy);
    }
}
