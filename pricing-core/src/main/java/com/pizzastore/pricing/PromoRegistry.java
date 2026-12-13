package com.pizzastore.pricing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** All known promo codes. Looks codes up case-insensitively and enforces conflicts. */
public final class PromoRegistry {

    // Promo rules from the brief
    public static final String ILOVEPIZZA = "ILOVEPIZZA";
    public static final BigDecimal ILOVEPIZZA_RATE = new BigDecimal("0.10");   // 10% off before tax

    public static final String SAVE5 = "SAVE5";
    public static final Money SAVE5_AMOUNT = Money.ofCents(500);               // $5 off
    public static final Money SAVE5_THRESHOLD = Money.ofCents(2000);           // when the order is over $20 before tax

    private final Map<String, Promo> promos = new LinkedHashMap<>();

    public PromoRegistry(List<Promo> all) {
        for (Promo p : all) {
            promos.put(p.code().toUpperCase(Locale.ROOT), p);
        }
    }

    /** The promo codes from the brief. */
    public static PromoRegistry standard() {
        return new PromoRegistry(List.of(
                new PercentOffPromo(ILOVEPIZZA, ILOVEPIZZA_RATE, Set.of(SAVE5)),
                new AmountOffOverThresholdPromo(SAVE5, SAVE5_AMOUNT, SAVE5_THRESHOLD, Set.of(ILOVEPIZZA))));
    }

    /**
     * Resolves the customer's codes into promos, in order. Rejects unknown codes,
     * duplicates and combinations that conflict (in either direction).
     */
    public List<Promo> resolve(List<String> codes) {
        List<Promo> result = new ArrayList<>();
        for (String raw : codes) {
            String code = raw.trim().toUpperCase(Locale.ROOT);
            Promo promo = promos.get(code);
            if (promo == null) {
                throw new IllegalArgumentException("'" + raw.trim() + "' is not a valid promo code.");
            }
            for (Promo existing : result) {
                if (existing.code().equalsIgnoreCase(code)) {
                    throw new IllegalArgumentException(code + " is already applied.");
                }
                if (cannotBeCombined(existing, promo)) {
                    throw new IllegalArgumentException(promo.code() + " cannot be combined with "
                            + existing.code() + ".");
                }
            }
            result.add(promo);
        }
        return result;
    }

    private static boolean cannotBeCombined(Promo a, Promo b) {
        return containsIgnoreCase(a.cannotCombineWith(), b.code())
                || containsIgnoreCase(b.cannotCombineWith(), a.code());
    }

    private static boolean containsIgnoreCase(Set<String> codes, String code) {
        return codes.stream().anyMatch(c -> c.equalsIgnoreCase(code));
    }
}
