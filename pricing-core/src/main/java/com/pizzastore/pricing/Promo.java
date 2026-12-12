package com.pizzastore.pricing;

import java.util.Optional;
import java.util.Set;

/**
 * A promo code (Strategy pattern). Each promo decides whether it applies, how much it
 * takes off, and which other codes it cannot be combined with (a deny-list). Adding a promo means
 * adding an implementation or registry entry; the pricing engine does not change.
 */
public interface Promo {

    /** The code the customer types, in upper case, e.g. "SAVE5". */
    String code();

    /** Codes this promo cannot be combined with (a deny-list). A pair conflicts if either promo lists the other. */
    Set<String> cannotCombineWith();

    /** Empty if the promo applies to this pre-tax subtotal; otherwise a message saying why not. */
    Optional<String> whyNotApplicable(Money subtotal);

    /** The discount to take off the given pre-tax amount (never more than the amount). */
    Money discount(Money amount);
}
