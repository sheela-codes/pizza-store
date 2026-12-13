package com.pizzastore.cli;

import com.pizzastore.pricing.LineItem;
import com.pizzastore.pricing.Order;
import com.pizzastore.pricing.PricingEngine;
import com.pizzastore.pricing.Quote;
import com.pizzastore.pricing.Tip;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The model: the order being built. Every change is checked with pricing-core before it is applied,
 * so the order is always valid, and listeners are told after each change (Observer) to reprint the total.
 */
public class OrderBuilder {

    private static final int MAX_NAME_LENGTH = 40;

    private final PricingEngine pricing;
    private final List<Consumer<OrderBuilder>> listeners = new ArrayList<>();
    private String name;
    private Order order = Order.empty();

    public OrderBuilder(PricingEngine pricing) {
        this.pricing = pricing;
    }

    public void onChange(Consumer<OrderBuilder> listener) {
        listeners.add(listener);
    }

    public String name() {
        return name;
    }

    public Order order() {
        return order;
    }

    /** The running total, from the same pricing code the server uses. */
    public Quote quote() {
        return pricing.quote(order);
    }

    public void setName(String newName) {
        String trimmed = newName == null ? "" : newName.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("The name cannot be empty.");
        }
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("The name can be at most " + MAX_NAME_LENGTH + " characters.");
        }
        name = trimmed;              // silent: the name doesn't change the order or its total
    }

    public void addItem(String size, int quantity, List<String> toppings) {
        List<LineItem> items = new ArrayList<>(order.items());
        items.add(new LineItem(normalize(size), quantity, toppings.stream().map(OrderBuilder::normalize).toList()));
        apply(new Order(items, order.promoCodes(), order.tip()));
    }

    /** Removes a line by its number as printed (1, 2, 3...). */
    public void removeItem(int lineNumber) {
        if (lineNumber < 1 || lineNumber > order.items().size()) {
            throw new IllegalArgumentException("There is no line " + lineNumber + ".");
        }
        List<LineItem> items = new ArrayList<>(order.items());
        items.remove(lineNumber - 1);
        apply(new Order(items, order.promoCodes(), order.tip()));
    }

    /** Replaces a line (new size, toppings or quantity), by its number as printed (1, 2, 3...). */
    public void replaceItem(int lineNumber, String size, int quantity, List<String> toppings) {
        if (lineNumber < 1 || lineNumber > order.items().size()) {
            throw new IllegalArgumentException("There is no line " + lineNumber + ".");
        }
        List<LineItem> items = new ArrayList<>(order.items());
        items.set(lineNumber - 1,
                new LineItem(normalize(size), quantity, toppings.stream().map(OrderBuilder::normalize).toList()));
        apply(new Order(items, order.promoCodes(), order.tip()));
    }

    public void addPromo(String code) {
        List<String> codes = new ArrayList<>(order.promoCodes());
        codes.add(code.trim().toUpperCase(Locale.ROOT));
        apply(new Order(order.items(), codes, order.tip()));
    }

    public void removePromo(String code) {
        List<String> codes = new ArrayList<>(order.promoCodes());
        if (!codes.remove(code.trim().toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Promo code " + code + " is not on the order.");
        }
        apply(new Order(order.items(), codes, order.tip()));
    }

    public void setTip(Tip tip) {
        apply(new Order(order.items(), order.promoCodes(), tip));
    }

    /** Starts a new, empty order with no name (the next order may be for someone else). Silent. */
    public void clear() {
        order = Order.empty();
        name = null;
    }

    /** Replaces the whole order, e.g. with a placed order loaded for editing. Checked, but silent. */
    public void load(String loadedName, Order loaded) {
        pricing.quote(loaded);
        name = loadedName;
        order = loaded;
    }

    /** Checks the new order with pricing-core first: an invalid change throws and is not applied. */
    private void apply(Order candidate) {
        pricing.quote(candidate);
        order = candidate;
        notifyListeners();
    }

    private void notifyListeners() {
        listeners.forEach(listener -> listener.accept(this));
    }

    private static String normalize(String text) {
        return text.trim().toLowerCase(Locale.ROOT);
    }
}
