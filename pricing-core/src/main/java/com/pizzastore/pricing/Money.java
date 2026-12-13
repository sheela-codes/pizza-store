package com.pizzastore.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * An amount of money in whole cents. Never uses floating point.
 * Percentages are applied with BigDecimal and rounded once, half-up, to the cent.
 */
public record Money(long cents) implements Comparable<Money> {

    public static final Money ZERO = new Money(0);

    public static Money ofCents(long cents) {
        return new Money(cents);
    }

    /**
     * Parses "12", "12.5" or "12.50" as dollars. Digits after the second decimal place are
     * dropped (truncated), so "36.99887" becomes $36.99: the customer is never charged more
     * than they typed.
     */
    public static Money parseDollars(String text) {
        BigDecimal dollars;
        try {
            dollars = new BigDecimal(text.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + text + "' is not a valid dollar amount.");
        }
        BigDecimal wholeCents = dollars.movePointRight(2).setScale(0, RoundingMode.DOWN);
        return new Money(wholeCents.longValueExact());
    }

    public Money plus(Money other) {
        return new Money(Math.addExact(cents, other.cents));
    }

    public Money minus(Money other) {
        return new Money(Math.subtractExact(cents, other.cents));
    }

    public Money times(int quantity) {
        return new Money(Math.multiplyExact(cents, quantity));
    }

    /** rate is a fraction, e.g. 0.08 for 8%. The result is rounded half-up to the cent. */
    public Money percent(BigDecimal rate) {
        BigDecimal exact = BigDecimal.valueOf(cents).multiply(rate);
        return new Money(exact.setScale(0, RoundingMode.HALF_UP).longValueExact());
    }

    public Money min(Money other) {
        return cents <= other.cents ? this : other;
    }

    public boolean isGreaterThan(Money other) {
        return cents > other.cents;
    }

    public boolean isNegative() {
        return cents < 0;
    }

    @Override
    public int compareTo(Money other) {
        return Long.compare(cents, other.cents);
    }

    /** "$12.34" (or "-$3.36" for a discount). */
    @Override
    public String toString() {
        long abs = Math.abs(cents);
        return (cents < 0 ? "-$" : "$") + (abs / 100) + "." + String.format("%02d", abs % 100);
    }
}
