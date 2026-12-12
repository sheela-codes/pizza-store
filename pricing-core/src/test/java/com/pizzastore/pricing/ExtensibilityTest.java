package com.pizzastore.pricing;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** New sizes, topping categories and promos are added as data, with no change to PricingEngine. */
class ExtensibilityTest {

    @Test
    void newSizeToppingCategoryAndPromoWorkWithoutChangingTheEngine() {
        Map<String, Money> sizes = new LinkedHashMap<>(Menu.standard().sizes());
        sizes.put("party", Money.ofCents(2000));                        // new size
        Map<String, BigDecimal> categories = Map.of(
                "basic", new BigDecimal("0.08"),
                "premium", new BigDecimal("0.11"),
                "gourmet", new BigDecimal("0.20"));                      // new category
        Map<String, String> toppings = new LinkedHashMap<>(Menu.standard().toppings());
        toppings.put("truffle", "gourmet");                             // new topping

        Promo halfOffParty = new Promo() {                              // new promo with its own rules
            public String code() { return "PARTY50"; }
            public Set<String> cannotCombineWith() { return Set.of("ILOVEPIZZA", "SAVE5"); }
            public Optional<String> whyNotApplicable(Money subtotal) { return Optional.empty(); }
            public Money discount(Money amount) { return amount.percent(new BigDecimal("0.5")); }
        };
        PromoRegistry promos = new PromoRegistry(List.of(halfOffParty));

        PricingEngine engine = new PricingEngine(new Menu(sizes, categories, toppings), promos,
                new BigDecimal("0.065"));

        // Party $20 + truffle 20% ($4) = $24, half off = $12, tax 6.5% = $0.78, total $12.78
        Quote q = engine.quote(new Order(List.of(new LineItem("party", 1, List.of("truffle"))),
                List.of("PARTY50"), Tip.NONE));
        assertEquals(Money.ofCents(2400), q.subtotal());
        assertEquals(Money.ofCents(1200), q.discount());
        assertEquals(Money.ofCents(1278), q.total());
    }
}
