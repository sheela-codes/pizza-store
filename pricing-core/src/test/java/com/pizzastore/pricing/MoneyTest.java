package com.pizzastore.pricing;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void percentRoundsHalfUpToTheCent() {
        // $33.56 x 10% = $3.356 -> $3.36
        assertEquals(Money.ofCents(336), Money.ofCents(3356).percent(new BigDecimal("0.10")));
        // $5.00 x 6.5% = $0.325 -> $0.33 (exactly half a cent rounds up)
        assertEquals(Money.ofCents(33), Money.ofCents(500).percent(new BigDecimal("0.065")));
        // $1.00 x 6.5% = $0.065 -> $0.07
        assertEquals(Money.ofCents(7), Money.ofCents(100).percent(new BigDecimal("0.065")));
    }

    @Test
    void parsesDollars() {
        assertEquals(Money.ofCents(450), Money.parseDollars("4.5"));
        assertEquals(Money.ofCents(1200), Money.parseDollars("12"));
        assertThrows(IllegalArgumentException.class, () -> Money.parseDollars("abc"));
    }

    @Test
    void dropsDigitsAfterTheSecondDecimalInsteadOfRounding() {
        // Truncated, never rounded up: the customer is not charged more than they typed
        assertEquals(Money.ofCents(3699), Money.parseDollars("36.99887"));
        assertEquals(Money.ofCents(100), Money.parseDollars("1.005"));
        assertEquals(Money.ofCents(499), Money.parseDollars("4.999"));
    }

    @Test
    void printsDollarsAndWholeCents() {
        assertEquals("$12.05", Money.ofCents(1205).toString());
        assertEquals("$0.00", Money.ZERO.toString());
        assertEquals("-$3.36", Money.ofCents(-336).toString());
    }
}
