package com.pizzastore.pricing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Computes the price of an order. Used by both the order builder (running total)
 * and the order service (authoritative total), so the two always agree.
 *
 * Order of operations:
 *   1. each pizza = base price + each topping (rate x base price, rounded to the cent)
 *   2. line total = pizza price x quantity; subtotal = sum of line totals
 *   3. promo discounts, applied in order to the pre-tax amount
 *   4. tax = 6.5% of the discounted amount, rounded to the cent
 *   5. tip = dollars, or a percentage of the amount after tax (rounded); tip is not taxed
 *   6. total = discounted amount + tax + tip
 */
public final class PricingEngine {

    public static final BigDecimal TAX_RATE = new BigDecimal("0.065");   // 6.5% of the total order
    public static final int MAX_PIZZAS_PER_ORDER = 20;
    public static final Money MAX_TIP = Money.ofCents(100_000);          // $1,000
    public static final BigDecimal MAX_TIP_PERCENT = new BigDecimal("100");

    private final Menu menu;
    private final PromoRegistry promos;
    private final BigDecimal taxRate;

    public PricingEngine(Menu menu, PromoRegistry promos, BigDecimal taxRate) {
        this.menu = menu;
        this.promos = promos;
        this.taxRate = taxRate;
    }

    public static PricingEngine standard() {
        return new PricingEngine(Menu.standard(), PromoRegistry.standard(), TAX_RATE);
    }

    public Menu menu() {
        return menu;
    }

    /** Prices the order, validating it first. Throws IllegalArgumentException with a clear message. */
    public Quote quote(Order order) {
        validate(order);

        // 1-2. Line items and subtotal
        List<Quote.LinePrice> lines = new ArrayList<>();
        Money subtotal = Money.ZERO;
        for (LineItem item : order.items()) {
            Money base = menu.basePrice(item.size());
            Money unit = base;
            for (String topping : item.toppings()) {
                unit = unit.plus(base.percent(menu.toppingRate(topping)));
            }
            Money lineTotal = unit.times(item.quantity());
            lines.add(new Quote.LinePrice(item, unit, lineTotal));
            subtotal = subtotal.plus(lineTotal);
        }

        // 3. Promo discounts (applicability is checked against the undiscounted subtotal)
        List<String> notes = new ArrayList<>();
        Money afterDiscount = subtotal;
        for (Promo promo : promos.resolve(order.promoCodes())) {
            var reason = promo.whyNotApplicable(subtotal);
            if (reason.isPresent()) {
                notes.add(reason.get());
                continue;
            }
            Money off = promo.discount(afterDiscount);
            afterDiscount = afterDiscount.minus(off);
            notes.add(promo.code() + " applied: -" + off + ".");
        }
        Money discount = subtotal.minus(afterDiscount);

        // 4. Tax on the discounted amount
        Money tax = afterDiscount.percent(taxRate);
        Money afterTax = afterDiscount.plus(tax);

        // 5. Tip
        Money tip = switch (order.tip()) {
            case Tip.None none -> Money.ZERO;
            case Tip.Dollars dollars -> dollars.amount();
            case Tip.Percent percent -> afterTax.percent(percent.percent().movePointLeft(2));
        };

        // 6. Total
        return new Quote(List.copyOf(lines), subtotal, discount, tax, tip,
                afterTax.plus(tip), List.copyOf(notes));
    }

    /** Extra check before sending to the restaurant: the order must not be empty. */
    public void validateForSubmission(Order order) {
        if (order.items().isEmpty()) {
            throw new IllegalArgumentException("Add at least one pizza before submitting.");
        }
        validate(order);
    }

    private void validate(Order order) {
        for (int i = 0; i < order.items().size(); i++) {
            LineItem item = order.items().get(i);
            String where = "Item " + (i + 1) + ": ";
            if (!menu.hasSize(item.size())) {
                throw new IllegalArgumentException(where + "unknown size '" + item.size() + "'. Choose one of: "
                        + String.join(", ", menu.sizes().keySet()) + ".");
            }
            if (item.quantity() < 1) {
                throw new IllegalArgumentException(where + "quantity must be at least 1.");
            }
            Set<String> seen = new HashSet<>();
            for (String topping : item.toppings()) {
                if (!menu.hasTopping(topping)) {
                    throw new IllegalArgumentException(where + "unknown topping '" + topping + "'.");
                }
                if (!seen.add(Menu.normalize(topping))) {
                    throw new IllegalArgumentException(where + "topping '" + topping
                            + "' is listed twice; each topping can be added once per pizza.");
                }
            }
        }
        if (order.totalPizzas() > MAX_PIZZAS_PER_ORDER) {
            throw new IllegalArgumentException("An order can have at most " + MAX_PIZZAS_PER_ORDER
                    + " pizzas (this one has " + order.totalPizzas() + ").");
        }
        switch (order.tip()) {
            case Tip.Dollars d -> {
                if (d.amount().isNegative()) throw new IllegalArgumentException("The tip cannot be negative.");
                if (d.amount().isGreaterThan(MAX_TIP)) throw new IllegalArgumentException("The tip cannot exceed " + MAX_TIP + ".");
            }
            case Tip.Percent p -> {
                if (p.percent().signum() < 0) throw new IllegalArgumentException("The tip cannot be negative.");
                if (p.percent().compareTo(MAX_TIP_PERCENT) > 0) throw new IllegalArgumentException("The tip cannot exceed 100%.");
            }
            case Tip.None n -> { }
        }
    }
}
