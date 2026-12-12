package com.pizzastore.pricing;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

/** A percentage off the pre-tax total, e.g. ILOVEPIZZA = 10% off. */
public record PercentOffPromo(String code, BigDecimal rate, Set<String> cannotCombineWith) implements Promo {

    @Override
    public Optional<String> whyNotApplicable(Money subtotal) {
        return Optional.empty();
    }

    @Override
    public Money discount(Money amount) {
        return amount.percent(rate).min(amount);
    }
}
