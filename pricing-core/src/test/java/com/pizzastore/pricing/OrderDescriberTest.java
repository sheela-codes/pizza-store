package com.pizzastore.pricing;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class OrderDescriberTest {

    @Test
    void describesQuantitySizeAndToppingsForEachLine() {
        Order order = new Order(List.of(
                new LineItem("large", 2, List.of("pepperoni", "bacon")),
                new LineItem("small", 1, List.of())), List.of("ILOVEPIZZA"), Tip.parse("15%"));
        assertEquals("""
                1. 2 x Large - pepperoni, bacon
                2. 1 x Small - no toppings
                Promo: ILOVEPIZZA
                Tip: 15%""", OrderDescriber.describe(order));
    }
}
