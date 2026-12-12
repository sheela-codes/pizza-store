package com.pizzastore.pricing;

import java.util.Optional;
import java.util.Set;

/** A fixed amount off when the pre-tax subtotal is strictly over a threshold, e.g. SAVE5. */
public record AmountOffOverThresholdPromo(String code, Money amountOff, Money threshold,
                                          Set<String> cannotCombineWith) implements Promo {

    @Override
    public Optional<String> whyNotApplicable(Money subtotal) {
        if (subtotal.isGreaterThan(threshold)) {
            return Optional.empty();
        }
        return Optional.of(code + " needs an order over " + threshold
                + " before tax (currently " + subtotal + ").");
    }

    @Override
    public Money discount(Money amount) {
        return amountOff.min(amount);
    }
}
