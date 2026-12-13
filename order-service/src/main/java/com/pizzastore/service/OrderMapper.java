package com.pizzastore.service;

import com.pizzastore.pricing.LineItem;
import com.pizzastore.pricing.Money;
import com.pizzastore.pricing.Order;
import com.pizzastore.pricing.Quote;
import com.pizzastore.pricing.Tip;
import com.pizzastore.service.api.LineItemRequest;
import com.pizzastore.service.api.LineItemResponse;
import com.pizzastore.service.api.OrderResponse;
import com.pizzastore.service.persistence.LineItemEntity;
import com.pizzastore.service.persistence.OrderEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Converts between the three shapes of an order:
 * the API request/response, pricing-core's Order and Quote, and the database entities.
 */
@Component
public class OrderMapper {

    // ---------- request -> pricing-core ----------

    /** Builds pricing-core's Order from the request fields. Bad input becomes InvalidOrderException (400). */
    public Order toPricingOrder(List<LineItemRequest> items, List<String> promoCodes, String tipType, String tipValue) {
        List<LineItem> lineItems = new ArrayList<>();
        List<LineItemRequest> requested = items == null ? List.of() : items;
        for (int i = 0; i < requested.size(); i++) {
            lineItems.add(toLineItem(requested.get(i), i + 1));
        }
        List<String> codes = new ArrayList<>();
        for (String code : promoCodes == null ? List.<String>of() : promoCodes) {
            if (code == null || code.isBlank()) {
                throw new InvalidOrderException("Promo codes cannot be empty.");
            }
            codes.add(code.trim().toUpperCase(Locale.ROOT));
        }
        return new Order(lineItems, codes, toTip(tipType, tipValue));
    }

    private LineItem toLineItem(LineItemRequest item, int number) {
        String where = "Item " + number + ": ";
        if (item == null) {
            throw new InvalidOrderException(where + "is empty.");
        }
        if (item.size() == null || item.size().isBlank()) {
            throw new InvalidOrderException(where + "size is required.");
        }
        if (item.quantity() == null) {
            throw new InvalidOrderException(where + "quantity is required.");
        }
        List<String> toppings = new ArrayList<>();
        for (String topping : item.toppings() == null ? List.<String>of() : item.toppings()) {
            if (topping == null || topping.isBlank()) {
                throw new InvalidOrderException(where + "toppings cannot be empty.");
            }
            toppings.add(normalize(topping));
        }
        return new LineItem(normalize(item.size()), item.quantity(), toppings);
    }

    /**
     * No tipType (or NONE) means no tip, and then tipValue must be absent.
     * DOLLARS or PERCENT without a tipValue means a tip of 0.
     */
    private Tip toTip(String tipType, String tipValue) {
        boolean hasValue = tipValue != null && !tipValue.isBlank();
        String type = tipType == null || tipType.isBlank() ? "NONE" : tipType.trim().toUpperCase(Locale.ROOT);
        try {
            return switch (type) {
                case "NONE" -> {
                    if (hasValue) {
                        throw new InvalidOrderException("tipValue is set but tipType is NONE or missing. Use DOLLARS or PERCENT.");
                    }
                    yield Tip.NONE;
                }
                case "DOLLARS" -> new Tip.Dollars(hasValue ? Money.parseDollars(tipValue) : Money.ZERO);
                case "PERCENT" -> new Tip.Percent(hasValue ? new BigDecimal(tipValue.trim()) : BigDecimal.ZERO);
                default -> throw new InvalidOrderException("tipType must be NONE, DOLLARS or PERCENT.");
            };
        } catch (NumberFormatException | ArithmeticException e) {
            throw new InvalidOrderException("'" + tipValue + "' is not a valid tip amount.");
        } catch (IllegalArgumentException e) {   // from Money.parseDollars
            throw new InvalidOrderException(e.getMessage());
        }
    }

    private static String normalize(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    // ---------- pricing-core -> entity ----------

    /** Copies the order's contents and its computed prices onto the entity (create and update). */
    public void applyQuote(OrderEntity entity, Order order, Quote quote) {
        List<LineItemEntity> items = new ArrayList<>();
        for (Quote.LinePrice line : quote.lines()) {
            LineItem item = line.item();
            items.add(new LineItemEntity(item.size(), item.quantity(), item.toppings(),
                    line.unitPrice().cents(), line.lineTotal().cents()));
        }
        entity.replaceLineItems(items);
        entity.replacePromoCodes(order.promoCodes());
        entity.setTotals(quote.subtotal().cents(), quote.discount().cents(), quote.tax().cents(),
                quote.tip().cents(), quote.total().cents());
    }

    // ---------- entity -> response ----------

    /** Must be called inside a transaction: it reads the line items and toppings. */
    public OrderResponse toResponse(OrderEntity entity) {
        List<LineItemResponse> items = entity.getLineItems().stream()
                .map(item -> new LineItemResponse(item.getSize(), item.getQuantity(), item.getToppings(),
                        dollars(item.getUnitPriceCents()), dollars(item.getLineTotalCents())))
                .toList();
        return new OrderResponse(
                entity.getId(),
                entity.getName(),
                entity.getStatus().name(),
                items,
                entity.getPromoCodes(),
                dollars(entity.getSubtotalCents()),
                dollars(entity.getDiscountCents()),
                dollars(entity.getTaxCents()),
                dollars(entity.getTipCents()),
                dollars(entity.getTotalCents()),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    /** 3698 cents -> "36.98". Exact: no floating point. */
    static String dollars(long cents) {
        return BigDecimal.valueOf(cents, 2).toPlainString();
    }
}
