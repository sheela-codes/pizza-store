package com.pizzastore.cli;

import com.pizzastore.pricing.LineItem;
import com.pizzastore.pricing.Money;
import com.pizzastore.pricing.Quote;
import com.pizzastore.pricing.Tip;

import java.io.PrintStream;
import java.util.List;
import java.util.Locale;

/**
 * The view. The order being built and an order returned by the service are printed with the same layout:
 *
 * <pre>
 *   Order e44d1469-... for Sam · NOT_STARTED
 *   1. 1 x Small  - pepperoni                    $5.40
 *   2. 1 x Medium - extra cheese                 $7.56
 *   Promo: SAVE5 (not applied: needs an order over $20.00 before tax)
 *   Tip: $10.00
 *   Subtotal $12.96 · Tax $0.84 · Tip $10.00 · Total $23.80
 * </pre>
 */
public class OrderPrinter {

    private final PrintStream out;

    public OrderPrinter(PrintStream out) {
        this.out = out;
    }

    /** The order being built, with the running total from pricing-core. */
    public void printDraft(OrderBuilder builder) {
        if (builder.order().items().isEmpty()) {
            out.println("  The order is empty.");
            return;
        }
        Quote quote = builder.quote();
        if (builder.name() != null) {
            out.println("  Order for " + builder.name());
        }
        for (int i = 0; i < quote.lines().size(); i++) {
            Quote.LinePrice line = quote.lines().get(i);
            LineItem item = line.item();
            printLine(i + 1, item.quantity(), item.size(), item.toppings(), line.lineTotal().toString());
        }
        for (String code : builder.order().promoCodes()) {
            String why = quote.notes().stream().filter(note -> note.startsWith(code + " needs")).findFirst()
                    .map(note -> " (not applied: " + note.substring(code.length() + 1)
                            .replaceAll(" \\(currently.*", "").replaceAll("\\.$", "") + ")")
                    .orElse("");
            out.println("  Promo: " + code + why);
        }
        tipLine(builder.order().tip());
        totals(quote.subtotal().toString(), quote.discount().cents(), quote.discount().toString(),
                quote.tax().toString(), quote.tip().cents(), quote.tip().toString(), quote.total().toString());
    }

    /** An order as the restaurant has it (its prices come from the service). */
    public void printServerOrder(String heading, ServerOrder order) {
        out.println("  " + heading + ": order " + order.id() + " for " + order.name() + " · " + order.status());
        for (int i = 0; i < order.items().size(); i++) {
            ServerOrder.Line line = order.items().get(i);
            printLine(i + 1, line.quantity(), line.size(), line.toppings(), "$" + line.lineTotal());
        }
        boolean noDiscount = isZero(order.discount());
        for (String code : order.promoCodes()) {
            out.println("  Promo: " + code + (noDiscount ? " (not applied)" : ""));
        }
        if (!isZero(order.tip())) {
            out.println("  Tip: $" + order.tip());
        }
        totals("$" + order.subtotal(), noDiscount ? 0 : 1, "$" + order.discount(), "$" + order.tax(),
                isZero(order.tip()) ? 0 : 1, "$" + order.tip(), "$" + order.total());
    }

    /** Warns if the running total shown while building differs from the service's (it never should). */
    public void compareTotals(Money localTotal, ServerOrder order) {
        if (!localTotal.toString().equals("$" + order.total())) {
            out.println("  Note: the service's total $" + order.total() + " differs from the preview " + localTotal + ".");
        }
    }

    public void message(String text) {
        out.println("  " + text);
    }

    // ---------- shared layout ----------

    private void printLine(int number, int quantity, String size, List<String> toppings, String price) {
        String what = quantity + " x " + String.format("%-6s", capitalize(size)) + " - "
                + (toppings.isEmpty() ? "no toppings" : String.join(", ", toppings));
        out.println(String.format("  %d. %-44s %8s", number, what, price));
    }

    private void tipLine(Tip tip) {
        switch (tip) {
            case Tip.None none -> { }
            case Tip.Dollars dollars -> out.println("  Tip: " + dollars.amount());
            case Tip.Percent percent -> out.println("  Tip: " + percent.percent().stripTrailingZeros().toPlainString() + "%");
        }
    }

    private void totals(String subtotal, long discountCents, String discount, String tax,
                        long tipCents, String tip, String total) {
        StringBuilder line = new StringBuilder("  Subtotal " + subtotal);
        if (discountCents > 0) {
            line.append(" · Discount -").append(discount);
        }
        line.append(" · Tax ").append(tax);
        if (tipCents > 0) {
            line.append(" · Tip ").append(tip);
        }
        line.append(" · Total ").append(total);
        out.println(line);
    }

    private static boolean isZero(String amount) {
        return new java.math.BigDecimal(amount).signum() == 0;
    }

    private static String capitalize(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }
}
