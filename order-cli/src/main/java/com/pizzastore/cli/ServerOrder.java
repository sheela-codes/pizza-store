package com.pizzastore.cli;

import java.util.List;
import java.util.UUID;

/** An order as the service returns it. Money is a decimal string, e.g. "36.98". */
public record ServerOrder(UUID id, String name, String status, List<Line> items, List<String> promoCodes,
                          String subtotal, String discount, String tax, String tip, String total) {

    public record Line(String size, int quantity, List<String> toppings, String unitPrice, String lineTotal) { }
}
