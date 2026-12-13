package com.pizzastore.pricing;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The menu as data: sizes and their base prices, topping categories and their rates,
 * and which category each topping belongs to. Adding a size, topping or category is a
 * new entry here; the pricing engine does not change.
 */
public final class Menu {

    // Prices and rates from the restaurant's rules
    public static final Money SMALL_PRICE = Money.ofCents(500);       // $5.00
    public static final Money MEDIUM_PRICE = Money.ofCents(700);      // $7.00
    public static final Money LARGE_PRICE = Money.ofCents(1200);      // $12.00

    public static final BigDecimal BASIC_TOPPING_RATE = new BigDecimal("0.08");     // 8% of the base price
    public static final BigDecimal PREMIUM_TOPPING_RATE = new BigDecimal("0.11");   // 11% of the base price

    public static final List<String> BASIC_TOPPINGS = List.of(
            "pepperoni", "sausage", "extra cheese", "onions", "black olives", "green peppers");
    public static final List<String> PREMIUM_TOPPINGS = List.of(
            "bacon", "chicken", "garlic", "artichoke hearts", "sun-dried tomatoes", "pineapple");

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
        sizes.put("small", SMALL_PRICE);
        sizes.put("medium", MEDIUM_PRICE);
        sizes.put("large", LARGE_PRICE);

        Map<String, BigDecimal> categories = new LinkedHashMap<>();
        categories.put("basic", BASIC_TOPPING_RATE);
        categories.put("premium", PREMIUM_TOPPING_RATE);

        Map<String, String> toppings = new LinkedHashMap<>();
        BASIC_TOPPINGS.forEach(t -> toppings.put(t, "basic"));
        PREMIUM_TOPPINGS.forEach(t -> toppings.put(t, "premium"));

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
