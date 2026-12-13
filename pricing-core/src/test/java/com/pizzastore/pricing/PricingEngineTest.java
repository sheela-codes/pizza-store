package com.pizzastore.pricing;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class PricingEngineTest {

    private final PricingEngine engine = PricingEngine.standard();

    private static Order order(List<LineItem> items, List<String> promos, Tip tip) {
        return new Order(items, promos, tip);
    }

    private static LineItem item(String size, int qty, String... toppings) {
        return new LineItem(size, qty, List.of(toppings));
    }

    @Test
    void basePricesBySize() {
        assertEquals(Money.ofCents(500), engine.quote(order(List.of(item("small", 1)), List.of(), Tip.NONE)).subtotal());
        assertEquals(Money.ofCents(700), engine.quote(order(List.of(item("medium", 1)), List.of(), Tip.NONE)).subtotal());
        assertEquals(Money.ofCents(1200), engine.quote(order(List.of(item("large", 1)), List.of(), Tip.NONE)).subtotal());
    }

    @Test
    void toppingsArePricedFromTheirPizzasBasePriceAndMultipliedByQuantity() {
        // Large: $12 + pepperoni 8% ($0.96) + bacon 11% ($1.32) = $14.28 each, x2 = $28.56
        Quote q = engine.quote(order(List.of(item("large", 2, "pepperoni", "bacon")), List.of(), Tip.NONE));
        assertEquals(Money.ofCents(1428), q.lines().get(0).unitPrice());
        assertEquals(Money.ofCents(2856), q.subtotal());
        // Medium: $7 + 11% = $0.77 -> $7.77
        assertEquals(Money.ofCents(777),
                engine.quote(order(List.of(item("medium", 1, "pineapple")), List.of(), Tip.NONE)).subtotal());
    }

    @Test
    void fullOrderWithIlovepizzaTaxAndPercentTip() {
        // subtotal $33.56 -> -10% ($3.36) = $30.20 -> tax 6.5% ($1.963 -> $1.96) = $32.16
        // -> tip 15% of $32.16 ($4.824 -> $4.82) -> total $36.98
        Quote q = engine.quote(order(
                List.of(item("large", 2, "pepperoni", "bacon"), item("small", 1)),
                List.of("ILOVEPIZZA"), Tip.parse("15%")));
        assertEquals(Money.ofCents(3356), q.subtotal());
        assertEquals(Money.ofCents(336), q.discount());
        assertEquals(Money.ofCents(196), q.tax());
        assertEquals(Money.ofCents(482), q.tip());
        assertEquals(Money.ofCents(3698), q.total());
    }

    @Test
    void totalIsAlwaysTheSumOfItsParts() {
        Quote q = engine.quote(order(
                List.of(item("medium", 3, "onions", "garlic"), item("large", 1, "chicken")),
                List.of("SAVE5"), Tip.parse("2.50")));
        assertEquals(q.subtotal().minus(q.discount()).plus(q.tax()).plus(q.tip()), q.total());
    }

    @Test
    void save5AppliesOnlyWhenStrictlyOverTwentyDollars() {
        // exactly $20.00 (4 small): not applied, with a note
        Quote atTwenty = engine.quote(order(List.of(item("small", 4)), List.of("SAVE5"), Tip.NONE));
        assertEquals(Money.ZERO, atTwenty.discount());
        assertTrue(atTwenty.notes().get(0).contains("over $20.00"));
        // $21.60 (4 small with onions): applied
        Quote over = engine.quote(order(List.of(item("small", 4, "onions")), List.of("SAVE5"), Tip.NONE));
        assertEquals(Money.ofCents(500), over.discount());
    }

    @Test
    void save5AndIlovepizzaCannotBeCombinedInEitherOrder() {
        List<LineItem> items = List.of(item("large", 2));
        assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(items, List.of("ILOVEPIZZA", "SAVE5"), Tip.NONE)));
        assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(items, List.of("SAVE5", "ILOVEPIZZA"), Tip.NONE)));
    }

    @Test
    void promoCodesAreCaseInsensitiveAndUnknownCodesAreRejected() {
        List<LineItem> items = List.of(item("large", 1));
        assertEquals(Money.ofCents(120), engine.quote(order(items, List.of("ilovepizza"), Tip.NONE)).discount());
        var e = assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(items, List.of("FREEPIZZA"), Tip.NONE)));
        assertTrue(e.getMessage().contains("not a valid promo code"));
    }

    @Test
    void tipIsNotTaxed() {
        Quote noTip = engine.quote(order(List.of(item("large", 1)), List.of(), Tip.NONE));
        Quote withTip = engine.quote(order(List.of(item("large", 1)), List.of(), Tip.parse("5")));
        assertEquals(noTip.tax(), withTip.tax());
        assertEquals(noTip.total().plus(Money.ofCents(500)), withTip.total());
    }

    @Test
    void dollarTipWithExtraDecimalsIsTruncatedAndPercentTipCanHaveAnyDecimals() {
        List<LineItem> items = List.of(item("large", 1));
        assertEquals(Money.ofCents(3699), engine.quote(order(items, List.of(), Tip.parse("36.99887"))).tip());
        // 17.555% of $12.78 (large $12.00 + tax $0.78) = $2.2435... -> $2.24
        assertEquals(Money.ofCents(224), engine.quote(order(items, List.of(), Tip.parse("17.555%"))).tip());
    }

    @Test
    void invalidInputGivesClearMessages() {
        assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(List.of(item("huge", 1)), List.of(), Tip.NONE)));
        assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(List.of(item("large", 1, "anchovies")), List.of(), Tip.NONE)));
        assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(List.of(item("large", 1, "bacon", "BACON")), List.of(), Tip.NONE)));
        assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(List.of(item("large", 0)), List.of(), Tip.NONE)));
        assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(List.of(item("large", 1)), List.of(), Tip.parse("-1"))));
        assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(List.of(item("large", 1)), List.of(), Tip.parse("150%"))));
    }

    @Test
    void atMostTwentyPizzasPerOrder() {
        assertDoesNotThrow(() -> engine.quote(order(List.of(item("small", 10), item("large", 10)), List.of(), Tip.NONE)));
        var e = assertThrows(IllegalArgumentException.class,
                () -> engine.quote(order(List.of(item("small", 10), item("large", 11)), List.of(), Tip.NONE)));
        assertTrue(e.getMessage().contains("at most 20"));
    }

    @Test
    void emptyOrderCanBeQuotedButNotSubmitted() {
        assertEquals(Money.ZERO, engine.quote(Order.empty()).total());
        assertThrows(IllegalArgumentException.class, () -> engine.validateForSubmission(Order.empty()));
    }
}
