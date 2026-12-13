package com.pizzastore.cli;

import com.pizzastore.pricing.LineItem;
import com.pizzastore.pricing.Menu;
import com.pizzastore.pricing.Money;
import com.pizzastore.pricing.Order;
import com.pizzastore.pricing.PricingEngine;
import com.pizzastore.pricing.Tip;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The controller: shows the menus, asks the questions, and calls the order builder (local changes)
 * or the order service. Sizes and toppings come from pricing-core's Menu, so a new size or topping
 * appears here without any change to the CLI.
 *
 * <p>It remembers every order placed in this session ("My orders"). Status, update, cancel and the
 * kitchen work on an order in progress: with one, it is used straight away; with several, the
 * customer picks one; with none, they can enter an order ID (e.g. one placed before restarting).
 */
public class MenuController {

    private static final List<String> MAIN_MENU = List.of(
            "Add a pizza",
            "Remove a pizza",
            "Change a pizza (size, toppings or quantity)",
            "Promo codes",
            "Add a tip",
            "Review my order",
            "Place my order",
            "My orders (status of each order)",
            "Update my order",
            "Cancel my order",
            "Kitchen: move an order forward (restaurant side, simulated)",
            "Kitchen: list all orders (restaurant side)");

    /** The statuses the kitchen still has work to do on. */
    private static final List<String> IN_PROGRESS = List.of("NOT_STARTED", "STARTED", "READY_FOR_PICKUP");

    /** Changing an order: the same edits for a placed order (then "Send my changes") and for the draft. */
    private static final List<String> EDIT_MENU = List.of(
            "Add a pizza", "Remove a pizza", "Change a pizza (size, toppings or quantity)", "Promo codes", "Change the tip");

    private static final List<String> UPDATE_MENU = concat(EDIT_MENU, "Send my changes");

    /** An order placed (or looked up) in this session. */
    private static final class Placed {
        final UUID id;
        /** What was placed, so an update keeps a percentage tip as a percentage. Null if looked up by ID. */
        Order order;
        /** The latest copy from the service. */
        ServerOrder latest;

        Placed(UUID id, Order order, ServerOrder latest) {
            this.id = id;
            this.order = order;
            this.latest = latest;
        }

        boolean inProgress() {
            return !latest.status().equals("DELIVERED") && !latest.status().equals("CANCELLED");
        }
    }

    private final PricingEngine pricing;
    private final OrderBuilder draft;
    private final OrderApi api;
    private final OrderPrinter printer;
    private final Prompt prompt;

    /** Every order placed or looked up in this session, oldest first. */
    private final List<Placed> orders = new ArrayList<>();

    /**
     * The Idempotency-Key of the order being placed. Created on the first attempt and kept until an
     * attempt succeeds, so trying again after a timeout can never place two orders.
     */
    private UUID pendingKey;

    public MenuController(PricingEngine pricing, OrderBuilder draft, OrderApi api, OrderPrinter printer, Prompt prompt) {
        this.pricing = pricing;
        this.draft = draft;
        this.api = api;
        this.printer = printer;
        this.prompt = prompt;
    }

    List<UUID> orderIds() { return orders.stream().map(o -> o.id).toList(); }
    long ordersInProgress() { return orders.stream().filter(Placed::inProgress).count(); }
    UUID pendingKey() { return pendingKey; }

    public void run() {
        prompt.say("Hello! Are you ready to place your order?");
        try {
            while (true) {
                prompt.say("");
                prompt.say(statusLine());
                int choice = prompt.choose("What would you like to do?", MAIN_MENU, "Quit");
                if (choice == 0) {
                    break;
                }
                handle(choice);
            }
        } catch (Prompt.EndOfInput e) {
            // input closed: leave quietly
        }
        prompt.say("Goodbye!");
    }

    /** E.g. "2 orders in progress · New order: 1 pizza, $5.33" (statuses as last heard from the service). */
    private String statusLine() {
        long inProgress = ordersInProgress();
        String placed = inProgress == 0 ? "" : inProgress + (inProgress == 1 ? " order" : " orders") + " in progress · ";
        int pizzas = draft.order().totalPizzas();
        String building = pizzas == 0 ? "New order: empty"
                : "New order: " + pizzas + (pizzas == 1 ? " pizza, " : " pizzas, ") + draft.quote().total();
        return placed + building;
    }

    private void handle(int choice) {
        try {
            switch (choice) {
                case 1, 2, 3, 4 -> edit(draft, choice);
                case 5 -> addTip(draft);
                case 6 -> review();
                case 7 -> placeOrder();
                case 8 -> myOrders();
                case 9 -> updateOrder();
                case 10 -> cancelOrder();
                case 11 -> kitchenAdvance();
                case 12 -> kitchenListOrders();
                default -> throw new IllegalStateException("Unexpected choice " + choice);
            }
        } catch (IllegalArgumentException e) {           // an invalid change: refused, nothing applied
            printer.message(e.getMessage());
        } catch (OrderApi.ApiException e) {              // the service said no (4xx)
            printer.message("Sorry, " + lowerFirst(e.getMessage()));
        } catch (OrderApi.UnavailableException e) {
            printer.message(e.getMessage());
        }
    }

    // ---------- building an order (local; the running total is printed after each change) ----------

    private void addPizza(OrderBuilder order) {
        String size = chooseSize("Select a size:");
        if (size == null) {
            return;
        }
        List<String> toppings = chooseToppings(size, List.of());
        int quantity = chooseQuantity(1);
        order.addItem(size, quantity, toppings);
    }

    /** Shows the sizes with their prices (from the Menu) and returns the chosen size, or null for Back. */
    private String chooseSize(String title) {
        Menu menu = pricing.menu();
        List<String> sizes = new ArrayList<>(menu.sizes().keySet());
        List<String> labels = sizes.stream()
                .map(size -> String.format("%-8s %s", capitalize(size), menu.basePrice(size)))
                .toList();
        int choice = prompt.choose(title, labels, "Back");
        return choice == 0 ? null : sizes.get(choice - 1);
    }

    /**
     * Shows the toppings grouped by category, numbered across the groups and priced for this size.
     * When adding (current is empty), Enter means no toppings. When changing, Enter keeps the current
     * toppings, 0 removes them all, and the current ones are marked with *.
     */
    private List<String> chooseToppings(String size, List<String> current) {
        Menu menu = pricing.menu();
        Map<String, List<String>> byCategory = new LinkedHashMap<>();
        menu.toppings().forEach((topping, category) ->
                byCategory.computeIfAbsent(category, c -> new ArrayList<>()).add(topping));
        List<String> numbered = new ArrayList<>();
        prompt.say("Select toppings for your " + capitalize(size) + ":");
        for (var group : byCategory.entrySet()) {
            Money each = menu.basePrice(size).percent(menu.toppingRate(group.getValue().get(0)));
            prompt.say("  " + capitalize(group.getKey()) + " (+" + each + " each)");
            StringBuilder row = new StringBuilder("   ");
            for (String topping : group.getValue()) {
                numbered.add(topping);
                row.append(numbered.size()).append(". ").append(topping)
                        .append(current.contains(topping) ? "*" : "").append("   ");
            }
            prompt.say(row.toString().stripTrailing());
        }
        if (current.isEmpty()) {
            return prompt.chooseMany("Numbers separated by commas, or Enter for none:", numbered.size())
                    .stream().map(n -> numbered.get(n - 1)).toList();
        }
        List<Integer> chosen = prompt.chooseManyOrKeep(
                "All the toppings you want (* = current), 0 for none, or Enter to keep them:", numbered.size());
        return chosen == null ? current : chosen.stream().map(n -> numbered.get(n - 1)).toList();
    }

    private int chooseQuantity(int current) {
        return prompt.number("How many? (1-" + PricingEngine.MAX_PIZZAS_PER_ORDER + ") [" + current + "]:",
                1, PricingEngine.MAX_PIZZAS_PER_ORDER, current);
    }

    /** One edit from EDIT_MENU: 1 add, 2 remove, 3 change a pizza, 4 promo codes, 5 tip. */
    private void edit(OrderBuilder order, int choice) {
        switch (choice) {
            case 1 -> addPizza(order);
            case 2 -> removePizza(order);
            case 3 -> changePizza(order);
            case 4 -> promoCodes(order);
            case 5 -> addTip(order);
            default -> throw new IllegalStateException("Unexpected choice " + choice);
        }
    }

    /** Changes one pizza: its size, its toppings or its quantity. The rest of the pizza stays as it was. */
    private void changePizza(OrderBuilder order) {
        List<LineItem> items = order.order().items();
        if (items.isEmpty()) {
            printer.message("The order is empty.");
            return;
        }
        int line = prompt.choose("Which pizza?", describe(items), "Back");
        if (line == 0) {
            return;
        }
        LineItem item = items.get(line - 1);
        int what = prompt.choose("What would you like to change?", List.of(
                "Size (now " + capitalize(item.size()) + ")",
                "Toppings (now " + (item.toppings().isEmpty() ? "none" : String.join(", ", item.toppings())) + ")",
                "Quantity (now " + item.quantity() + ")"), "Back");
        switch (what) {
            case 0 -> { }
            case 1 -> {
                String size = chooseSize("New size:");
                if (size != null) {
                    order.replaceItem(line, size, item.quantity(), item.toppings());
                }
            }
            case 2 -> order.replaceItem(line, item.size(), item.quantity(), chooseToppings(item.size(), item.toppings()));
            case 3 -> order.replaceItem(line, item.size(), chooseQuantity(item.quantity()), item.toppings());
            default -> throw new IllegalStateException("Unexpected choice " + what);
        }
    }

    private void removePizza(OrderBuilder order) {
        List<LineItem> items = order.order().items();
        if (items.isEmpty()) {
            printer.message("The order is empty.");
            return;
        }
        int line = prompt.choose("Which pizza should be removed?", describe(items), "Back");
        if (line > 0) {
            order.removeItem(line);
        }
    }

    /** Add or remove a promo code. Removing is how a customer switches, e.g. from SAVE5 to ILOVEPIZZA. */
    private void promoCodes(OrderBuilder order) {
        List<String> codes = order.order().promoCodes();
        prompt.say("Promo codes on this order: " + (codes.isEmpty() ? "none" : String.join(", ", codes)));
        int choice = prompt.choose("What would you like to do?", List.of("Add a promo code", "Remove a promo code"), "Back");
        if (choice == 1) {
            String code = prompt.ask("Promo code:");
            if (!code.isEmpty()) {
                order.addPromo(code);
            }
        } else if (choice == 2) {
            if (codes.isEmpty()) {
                printer.message("There are no promo codes on this order.");
                return;
            }
            int which = prompt.choose("Which promo code should be removed?", codes, "Back");
            if (which > 0) {
                order.removePromo(codes.get(which - 1));
            }
        }
    }

    private void addTip(OrderBuilder order) {
        String answer = prompt.ask("Tip: an amount like 5 or 5.50, a percentage like 15%, or 'none':");
        if (!answer.isEmpty()) {
            order.setTip(answer.equalsIgnoreCase("none") ? Tip.NONE : Tip.parse(answer));
        }
    }

    // ---------- talking to the restaurant ----------

    private void placeOrder() {
        if (draft.order().items().isEmpty()) {
            printer.message(orders.isEmpty()
                    ? "Your order is empty. Add a pizza first (option 1)."
                    : "Your new order is empty. To place another order, add a pizza first (option 1).");
            return;
        }
        while (draft.name() == null) {
            try {
                draft.setName(prompt.ask("What name should we put the order under?"));
            } catch (IllegalArgumentException e) {
                printer.message(e.getMessage());
            }
        }
        if (pendingKey == null) {
            pendingKey = UUID.randomUUID();
        }
        try {
            OrderApi.Created result = api.create(pendingKey, draft.name(), draft.order());
            pendingKey = null;
            Placed placed = remember(result.order());
            if (result.created()) {
                placed.order = draft.order();
                printer.printServerOrder("Order placed", result.order());
                printer.compareTotals(draft.quote().total(), result.order());
            } else {
                printer.printServerOrder("This order was already placed by an earlier attempt", result.order());
                printer.message("That is the copy the restaurant has. Choose 'Update my order' to change it.");
            }
            printer.message("Your order ID is " + placed.id + ". Keep it to check, update or cancel your order later.");
            printer.message(result.order().name() + "'s order is placed. Ready for the next order: choose 1 to add a pizza.");
            draft.clear();                                // ready for a new order
        } catch (OrderApi.UnavailableException e) {
            printer.message(e.getMessage());
            printer.message("Your order may or may not have been placed. Choose 'Place my order' again:"
                    + " it is safe, it cannot be placed twice.");
        }
    }

    /**
     * The order being built if there is one; otherwise a pointer to start one, and the orders in progress.
     */
    private void review() {
        if (!draft.order().items().isEmpty()) {
            printer.message("Your new order (not placed yet):");
            printer.printDraft(draft);
            long inProgress = ordersInProgress();
            if (inProgress > 0) {
                printer.message("You also have " + inProgress + (inProgress == 1 ? " order" : " orders")
                        + " in progress: choose 8 to see them.");
            }
            return;
        }
        if (orders.isEmpty()) {
            printer.message("You haven't added anything yet. Choose 1 to add a pizza.");
            return;
        }
        printer.message("Your new order is empty. Choose 1 to add a pizza.");
        refreshAndList();
    }

    /** Every order of this session with its status, refreshed from the service; or look one up by ID. */
    private void myOrders() {
        if (orders.isEmpty()) {
            printer.message("You haven't placed an order in this session.");
        } else {
            refreshAndList();
        }
        String answer = prompt.ask("Enter a number to see an order in full, an order ID to look one up,"
                + " or press Enter to go back:");
        if (answer.isEmpty()) {
            return;
        }
        if (answer.matches("\\d+")) {
            int number = Integer.parseInt(answer);
            if (number < 1 || number > orders.size()) {
                printer.message("There is no order " + number + ".");
                return;
            }
            printer.printServerOrder("Order " + number, orders.get(number - 1).latest);
            return;
        }
        ServerOrder found = api.get(parseId(answer));
        remember(found);
        printer.printServerOrder("Order", found);
    }

    private void refreshAndList() {
        prompt.say("  Your orders (this session):");
        for (int i = 0; i < orders.size(); i++) {
            Placed placed = orders.get(i);
            try {
                placed.latest = api.get(placed.id);
                printer.message((i + 1) + ". " + summary(placed.latest));
            } catch (RuntimeException e) {
                printer.message((i + 1) + ". " + summary(placed.latest) + " (could not refresh: " + e.getMessage() + ")");
            }
        }
    }

    /**
     * With a placed order in progress: change it in a sub-menu and send it only on "Send my changes".
     * With none: enter an order ID, or press Enter to change the order being built.
     */
    private void updateOrder() {
        Placed placed = pickOrderInProgress("update",
                "Enter the order ID of a placed order, or press Enter to change the order you're building:");
        if (placed == null) {
            if (ordersInProgress() == 0 && lastAnswerWasEnter) {
                editDraft();
            }
            return;
        }
        updatePlacedOrder(placed);
    }

    /** Changes the order being built. Changes apply right away; the running total is printed after each one. */
    private void editDraft() {
        printer.printDraft(draft);
        while (true) {
            prompt.say("");
            int choice = prompt.choose("Change the order you're building:", EDIT_MENU, "Done");
            if (choice == 0) {
                return;
            }
            try {
                edit(draft, choice);
            } catch (IllegalArgumentException e) {
                printer.message(e.getMessage());
            }
        }
    }

    private void updatePlacedOrder(Placed placed) {
        UUID id = placed.id;
        ServerOrder current = api.get(id);
        placed.latest = current;
        if (!current.status().equals("NOT_STARTED")) {
            printer.message("Sorry, order " + id + " is " + current.status() + " and can no longer be changed.");
            return;
        }
        OrderBuilder edit = new OrderBuilder(pricing);
        edit.load(current.name(), placed.order != null ? placed.order : fromServer(current));
        edit.onChange(printer::printDraft);
        printer.printDraft(edit);

        int send = UPDATE_MENU.size();
        while (true) {
            prompt.say("");
            int choice = prompt.choose("Update " + current.name() + "'s order " + id + " (" + current.status() + "):",
                    UPDATE_MENU, "Back (discard changes)");
            try {
                if (choice == 0) {
                    printer.message("No changes sent.");
                    return;
                }
                if (choice < send) {
                    edit(edit, choice);
                    continue;
                }
                if (edit.order().items().isEmpty()) {
                    printer.message("An order needs at least one pizza. To drop it, choose 'Cancel my order'.");
                    continue;
                }
                ServerOrder updated = api.update(id, edit.order());
                placed.order = edit.order();
                placed.latest = updated;
                printer.printServerOrder("Order updated", updated);
                printer.compareTotals(edit.quote().total(), updated);
                return;
            } catch (IllegalArgumentException e) {
                printer.message(e.getMessage());
            }
        }
    }

    private void cancelOrder() {
        Placed placed = pickOrderInProgress("cancel", "Enter its order ID (or press Enter to go back):");
        if (placed != null && prompt.yes("Cancel " + placed.latest.name() + "'s order " + placed.id + "?")) {
            ServerOrder cancelled = api.cancel(placed.id);
            placed.latest = cancelled;
            printer.printServerOrder("Order cancelled", cancelled);
        }
    }

    /**
     * Restaurant side: lists every order in progress in the restaurant (not just this session's), with its
     * full order ID, and moves the one the kitchen picks one step forward.
     */
    private void kitchenAdvance() {
        List<ServerOrder> inProgress = api.list(IN_PROGRESS);
        if (inProgress.isEmpty()) {
            printer.message("Kitchen: there are no orders in progress.");
            return;
        }
        List<String> labels = inProgress.stream().map(order -> summary(order, true)).toList();
        int choice = prompt.choose("Kitchen: which order should move forward? (newest first)", labels, "Back");
        if (choice == 0) {
            return;
        }
        ServerOrder order = api.advance(inProgress.get(choice - 1).id());
        refreshIfOurs(order);
        printer.message("Kitchen: " + order.name() + "'s order " + order.id() + " is now " + order.status() + ".");
    }

    /** Restaurant side: every order in the restaurant (the latest 100), or only those in progress. */
    private void kitchenListOrders() {
        int which = prompt.choose("Show which orders?", List.of("All orders", "Orders in progress"), "Back");
        if (which == 0) {
            return;
        }
        List<ServerOrder> found = api.list(which == 1 ? List.of() : IN_PROGRESS);
        if (found.isEmpty()) {
            printer.message(which == 1 ? "There are no orders yet." : "There are no orders in progress.");
            return;
        }
        prompt.say(which == 1 ? "  All orders (newest first):" : "  Orders in progress (newest first):");
        for (int i = 0; i < found.size(); i++) {
            printer.message((i + 1) + ". " + summary(found.get(i), true));
        }
        String answer = prompt.ask("Enter a number to see an order in full, or press Enter to go back:");
        if (answer.matches("\\d+")) {
            int number = Integer.parseInt(answer);
            if (number >= 1 && number <= found.size()) {
                printer.printServerOrder("Order " + number, found.get(number - 1));
            } else {
                printer.message("There is no order " + number + ".");
            }
        }
    }

    /** If the kitchen changed one of this session's orders, keep our copy current. */
    private void refreshIfOurs(ServerOrder order) {
        for (Placed placed : orders) {
            if (placed.id.equals(order.id())) {
                placed.latest = order;
            }
        }
    }

    // ---------- choosing an order ----------

    /** Set by pickOrderInProgress: true when the customer pressed Enter instead of entering an ID. */
    private boolean lastAnswerWasEnter;

    /**
     * One order in progress: that one. Several: the customer picks. None: they can enter an order ID
     * (e.g. one placed before restarting the CLI); null if they go back.
     */
    private Placed pickOrderInProgress(String purpose, String askForId) {
        lastAnswerWasEnter = false;
        List<Placed> inProgress = orders.stream().filter(Placed::inProgress).toList();
        if (inProgress.size() == 1) {
            return inProgress.get(0);
        }
        if (inProgress.size() > 1) {
            List<String> labels = inProgress.stream().map(p -> summary(p.latest)).toList();
            int choice = prompt.choose("Which order would you like to " + purpose + "?", labels, "Back");
            return choice == 0 ? null : inProgress.get(choice - 1);
        }
        String answer = prompt.ask("You have no orders in progress in this session. " + askForId);
        if (answer.isEmpty()) {
            lastAnswerWasEnter = true;
            return null;
        }
        return remember(api.get(parseId(answer)));
    }

    /** Adds the order to this session's list, or refreshes it if it is already there. */
    private Placed remember(ServerOrder order) {
        for (Placed placed : orders) {
            if (placed.id.equals(order.id())) {
                placed.latest = order;
                return placed;
            }
        }
        Placed placed = new Placed(order.id(), null, order);
        orders.add(placed);
        return placed;
    }

    /** "Amy · 1 x Medium, 2 x Large · NOT_STARTED · $8.05 (baa9f0f4…)" */
    private static String summary(ServerOrder order) {
        return summary(order, false);
    }

    /** With fullId, the whole order ID instead of its first 8 characters (for the kitchen). */
    private static String summary(ServerOrder order, boolean fullId) {
        String pizzas = order.items().stream()
                .map(line -> line.quantity() + " x " + capitalize(line.size()))
                .collect(Collectors.joining(", "));
        return order.name() + " · " + (pizzas.isEmpty() ? "no pizzas" : pizzas) + " · " + order.status()
                + " · $" + order.total() + " (" + (fullId ? order.id().toString() : order.id().toString().substring(0, 8) + "…") + ")";
    }

    // ---------- helpers ----------

    /**
     * An order placed in another session, rebuilt from the service's copy. The service returns the tip
     * as an amount, so a percentage tip comes back as dollars.
     */
    private static Order fromServer(ServerOrder order) {
        List<LineItem> items = order.items().stream()
                .map(line -> new LineItem(line.size(), line.quantity(), line.toppings()))
                .toList();
        BigDecimal tip = new BigDecimal(order.tip());
        return new Order(items, order.promoCodes(),
                tip.signum() == 0 ? Tip.NONE : new Tip.Dollars(Money.parseDollars(order.tip())));
    }

    private static List<String> describe(List<LineItem> items) {
        return items.stream()
                .map(item -> item.quantity() + " x " + capitalize(item.size()) + " - "
                        + (item.toppings().isEmpty() ? "no toppings" : String.join(", ", item.toppings())))
                .toList();
    }

    private static List<String> concat(List<String> list, String last) {
        List<String> all = new ArrayList<>(list);
        all.add(last);
        return List.copyOf(all);
    }

    private static UUID parseId(String text) {
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("'" + text + "' is not an order ID. It looks like 9f1c2b7e-4a3d-4c8e-9b1a-2d6f0e5a7c31.");
        }
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String lowerFirst(String text) {
        return text == null || text.isEmpty() ? "" : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
