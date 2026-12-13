package com.pizzastore.cli;

import com.pizzastore.pricing.Order;
import com.pizzastore.pricing.PricingEngine;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The menu CLI driven by scripted answers, with a fake order service (no network).
 * Main menu: 1 add, 2 remove, 3 change a pizza (then 1 size, 2 toppings, 3 quantity),
 * 4 promo codes (1 add, 2 remove), 5 tip, 6 review, 7 place, 8 my orders, 9 update, 10 cancel,
 * 11 kitchen: move an order forward (picks from every order in progress, newest first), 12 kitchen: list
 * all orders (1 all, 2 in progress), 0 quit. Edit sub-menus: 1 add, 2 remove, 3 change a pizza, 4 promo codes, 5 tip (6 send).
 * Topping numbers follow the menu: 1 = pepperoni ... 7 = bacon. Sizes: 1 = small, 2 = medium, 3 = large.
 */
class MenuControllerTest {

    private static final String[] ADD_SMALL = {"1", "1", "", ""};          // add, small, no toppings, quantity 1

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final FakeApi api = new FakeApi();
    private OrderBuilder draft;
    private MenuController cli;

    private void run(String... answers) {
        PrintStream out = new PrintStream(output, true);
        PricingEngine pricing = PricingEngine.standard();
        draft = new OrderBuilder(pricing);
        OrderPrinter printer = new OrderPrinter(out);
        draft.onChange(printer::printDraft);
        cli = new MenuController(pricing, draft, api, printer,
                new Prompt(new Scanner(String.join("\n", answers) + "\n"), out));
        cli.run();
    }

    private static String[] script(Object... parts) {
        List<String> answers = new ArrayList<>();
        for (Object part : parts) {
            if (part instanceof String[] many) {
                answers.addAll(List.of(many));
            } else {
                answers.add((String) part);
            }
        }
        return answers.toArray(String[]::new);
    }

    // ---------- building ----------

    @Test
    void runningTotalReachesTheWorkedExample() {
        run(script("1", "3", "1, 7", "2",                // 2 x large with pepperoni and bacon
                ADD_SMALL,
                "4", "1", "ILOVEPIZZA",
                "5", "15%",
                "0"));
        assertTrue(output().contains("Total $36.98"), output());
    }

    @Test
    void toppingPricesAreShownForTheChosenSize() {
        run(script("1", "3", "", "", "0"));
        assertTrue(output().contains("Basic (+$0.96 each)"), output());
        assertTrue(output().contains("Premium (+$1.32 each)"), output());
    }

    @Test
    void wrongAnswersAreAskedAgainAndInvalidChangesRefused() {
        run(script("1", "9", "abc", "3", "", "",         // two wrong size answers, then large
                "4", "1", "SAVE5",
                "4", "1", "ILOVEPIZZA",                  // cannot be combined with SAVE5: refused
                "0"));
        assertTrue(output().contains("Please choose a number from the list."), output());
        assertEquals(1, draft.order().items().size());
        assertEquals(List.of("SAVE5"), draft.order().promoCodes());
        assertTrue(output().contains("cannot be combined"), output());
    }

    @Test
    void switchFromSave5ToIlovepizzaByRemovingAPromoCode() {
        run(script("1", "3", "", "2",                    // 2 x large: $24, so SAVE5 applies
                "4", "1", "SAVE5",
                "4", "2", "1",                           // remove SAVE5
                "4", "1", "ILOVEPIZZA",                  // now allowed
                "0"));
        assertEquals(List.of("ILOVEPIZZA"), draft.order().promoCodes());
    }

    @Test
    void changeAPizzasQuantity() {
        run(script("1", "3", "", "2",                    // 2 x large
                "3", "1", "3", "1",                      // change pizza 1: quantity -> 1
                "0"));
        assertEquals(1, draft.order().items().get(0).quantity());
    }

    @Test
    void changeAPizzasSizeAndToppingsKeepsTheRest() {
        run(script("1", "3", "1", "2",                   // 2 x large, pepperoni
                "3", "1", "1", "2",                      // change pizza 1: size -> medium
                "3", "1", "2", "2, 7",                   // change pizza 1: toppings -> sausage, bacon
                "3", "1", "2", "",                       // toppings again: Enter keeps them
                "0"));
        var item = draft.order().items().get(0);
        assertEquals("medium", item.size());
        assertEquals(List.of("sausage", "bacon"), item.toppings());
        assertEquals(2, item.quantity(), "the quantity was not touched");
        assertTrue(output().contains("pepperoni*"), "current toppings are marked with *: " + output());
    }

    @Test
    void zeroRemovesAllToppings() {
        run(script("1", "3", "1, 7", "",
                "3", "1", "2", "0",
                "0"));
        assertTrue(draft.order().items().get(0).toppings().isEmpty());
    }

    @Test
    void updateWithoutAnOrderChangesTheOrderBeingBuilt() {
        run(script("1", "3", "", "2",                    // 2 x large, not placed yet
                "9", "",                                 // update, no order ID: the order being built
                "3", "1", "3", "1",                      // change pizza 1: quantity -> 1
                "0",                                     // done
                "0"));
        assertEquals(1, draft.order().items().get(0).quantity());
        assertTrue(api.createKeys.isEmpty() && api.updates.isEmpty(), "nothing was sent");
    }

    // ---------- placing ----------

    @Test
    void placingAgainAfterNoAnswerReusesTheSameIdempotencyKey() {
        api.createFailuresLeft = 1;
        run(script(ADD_SMALL, "7", "Sheela",            // no answer from the service
                "7",                                     // the customer tries again
                "0"));
        assertTrue(output().contains("it cannot be placed twice"), output());
        assertEquals(2, api.createKeys.size());
        assertEquals(api.createKeys.get(0), api.createKeys.get(1), "the retry must send the same key");
        assertEquals(1, cli.orderIds().size());
        assertEquals(null, cli.pendingKey());
    }

    @Test
    void theNextOrderGetsANewKeyAndAsksForANameAgain() {
        run(script(ADD_SMALL, "7", "Sheela", ADD_SMALL, "7", "Amy", "0"));
        assertEquals(2, api.createKeys.size());
        assertNotEquals(api.createKeys.get(0), api.createKeys.get(1));
        assertEquals(2, cli.orderIds().size());
    }

    @Test
    void placingAnEmptyNewOrderExplainsWhatToDo() {
        run(script(ADD_SMALL, "7", "Amy", "7", "0"));
        assertTrue(output().contains("Amy's order is placed. Ready for the next order"), output());
        assertTrue(output().contains("Your new order is empty. To place another order, add a pizza first"), output());
    }

    @Test
    void statusLineShowsOrdersInProgressAndTheNewOrder() {
        run(script(ADD_SMALL, "7", "Amy", ADD_SMALL, "7", "Sam", ADD_SMALL, "0"));
        assertTrue(output().contains("2 orders in progress · New order: 1 pizza, $5.33"), output());
    }

    // ---------- my orders, update, cancel, kitchen ----------

    @Test
    void myOrdersListsEveryOrderWithItsCurrentStatus() {
        run(script(ADD_SMALL, "7", "Amy", "1", "3", "", "2", "7", "Sam",
                "11", "2",                               // newest first: 1 = Sam, 2 = Amy; the kitchen picks Amy's
                "8", "",                                 // my orders
                "0"));
        String out = output();
        assertTrue(out.contains("Kitchen: which order should move forward?"), out);
        assertTrue(out.contains("1. Amy · 1 x Small · STARTED"), out);
        assertTrue(out.contains("2. Sam · 2 x Large · NOT_STARTED"), out);
    }

    @Test
    void withSeveralOrdersTheCustomerPicksWhichOneToCancel() {
        run(script(ADD_SMALL, "7", "Amy", ADD_SMALL, "7", "Sam",
                "10", "2", "y",                          // cancel Sam's
                "0"));
        assertEquals("NOT_STARTED", api.statusOf("Amy"));
        assertEquals("CANCELLED", api.statusOf("Sam"));
    }

    @Test
    void updateIsSentOnlyWhenTheCustomerChoosesSend() {
        run(script(ADD_SMALL, "7", "Sheela",
                "9", "1", "3", "", "",                   // update: add a large
                "6",                                     // send my changes
                "9", "2", "1", "0",                      // update again: remove a pizza, then go back
                "0"));
        assertEquals(1, api.updates.size(), "the discarded second edit was not sent");
        assertEquals(2, api.updates.get(0).items().size());
    }

    @Test
    void cancelAndUpdateAreRefusedOnceTheKitchenStarted() {
        run(script(ADD_SMALL, "7", "Sheela",
                "11", "1",                               // kitchen starts the only order in progress
                "9",                                     // update: refused before editing
                "10", "y",                               // cancel: refused by the service
                "0"));
        assertTrue(output().contains("Kitchen: Sheela's order"), output());
        assertTrue(output().contains("is STARTED and can no longer be changed"), output());
        assertTrue(output().contains("Sorry, order is STARTED and can no longer be changed."), output());
        assertEquals(0, api.updates.size());
    }

    @Test
    void aDeliveredOrderStaysInTheListButIsNoLongerInProgress() {
        run(script(ADD_SMALL, "7", "Amy",
                "11", "1", "11", "1", "11", "1",         // the kitchen takes it all the way to DELIVERED
                ADD_SMALL,                               // a new order
                "6",                                     // review: only the new order
                "8", "",                                 // my orders: Amy's is still listed, as DELIVERED
                "0"));
        String out = output();
        assertEquals(0, cli.ordersInProgress());
        assertTrue(out.contains("is now DELIVERED"), out);
        String review = out.substring(out.lastIndexOf("Your new order (not placed yet):"), out.lastIndexOf("Your orders"));
        assertFalse(review.contains("in progress"), review);
        assertFalse(review.contains("Order for Amy"), "the name is not carried to the next order: " + review);
        assertTrue(out.contains("1. Amy · 1 x Small · DELIVERED"), out);
    }

    @Test
    void reviewShowsTheRightThing() {
        run(script("6",                                  // nothing yet
                ADD_SMALL, "6",                          // the draft
                "7", "Sheela", "11", "1",                // place it; the kitchen starts it
                "6",                                     // draft is empty: the orders, with their status
                "0"));
        String out = output();
        assertTrue(out.contains("You haven't added anything yet."), out);
        assertTrue(out.contains("Your new order (not placed yet):"), out);
        assertTrue(out.contains("Your new order is empty. Choose 1 to add a pizza."), out);
        assertTrue(out.contains("1. Sheela · 1 x Small · STARTED"), out);
    }

    @Test
    void draftAndPlacedOrderUseTheSameLayout() {
        run(script("1", "1", "1", "",                    // small, pepperoni
                "4", "1", "SAVE5",                       // not applied: under $20
                "7", "Sam",
                "0"));
        String out = output();
        assertTrue(out.contains("Promo: SAVE5 (not applied: needs an order over $20.00 before tax)"), out);
        assertTrue(out.contains("1. 1 x Small  - pepperoni"), out);
        assertFalse(out.contains("Order for Sam"), "entering the name does not reprint the draft: " + out);
        assertTrue(out.contains("Order placed: order"), out);
    }

    @Test
    void kitchenPicksAnyOrderInProgressIncludingOtherCustomers() {
        UUID other = api.placeElsewhere("Zoe");          // placed from another phone, not this session
        run(script(ADD_SMALL, "7", "Amy", ADD_SMALL, "7", "Sam",
                "11", "3",                               // newest first: 1 = Sam, 2 = Amy, 3 = Zoe
                "0"));
        String out = output();
        assertTrue(out.contains(other.toString()), "the kitchen list shows full order IDs: " + out);
        assertEquals("STARTED", api.statusOf("Zoe"));
        assertEquals("NOT_STARTED", api.statusOf("Amy"));
        assertEquals("NOT_STARTED", api.statusOf("Sam"));
    }

    @Test
    void kitchenListsAllOrdersOrOnlyThoseInProgress() {
        run(script(ADD_SMALL, "7", "Amy", ADD_SMALL, "7", "Sam",
                "10", "1", "y",                          // cancel Amy's (1 = Amy in "my orders" order)
                "12", "1", "",                           // all orders
                "12", "2", "",                           // in progress only
                "0"));
        String out = output();
        String all = out.substring(out.indexOf("All orders (newest first):"), out.indexOf("Orders in progress (newest first):"));
        String inProgress = out.substring(out.indexOf("Orders in progress (newest first):"));
        assertTrue(all.contains("Sam") && all.contains("Amy · 1 x Small · CANCELLED"), all);
        assertTrue(inProgress.contains("Sam") && !inProgress.contains("Amy ·"), inProgress);
    }

    @Test
    void endOfInputExitsQuietly() {
        run("1");
        assertTrue(output().contains("Goodbye!"), output());
    }

    private String output() {
        return output.toString();
    }

    /** One order per Idempotency-Key; can fail creates; refuses changes once started, like the real service. */
    private static class FakeApi implements OrderApi {
        final List<UUID> createKeys = new ArrayList<>();
        final List<Order> updates = new ArrayList<>();
        int createFailuresLeft;

        private final Map<UUID, UUID> idByKey = new HashMap<>();
        private final Map<UUID, String> names = new LinkedHashMap<>();
        private final Map<UUID, String> statuses = new HashMap<>();
        private final Map<UUID, Order> contents = new HashMap<>();

        /** An order placed by someone else (another client), so it is not in this session's list. */
        UUID placeElsewhere(String name) {
            return create(UUID.randomUUID(), name,
                    new Order(List.of(new com.pizzastore.pricing.LineItem("small", 1, List.of())), List.of(),
                            com.pizzastore.pricing.Tip.NONE)).order().id();
        }

        @Override
        public List<ServerOrder> list(List<String> wanted) {
            List<UUID> newestFirst = new ArrayList<>(names.keySet());
            java.util.Collections.reverse(newestFirst);
            return newestFirst.stream()
                    .filter(id -> wanted.isEmpty() || wanted.contains(statuses.get(id)))
                    .map(this::server)
                    .toList();
        }

        String statusOf(String name) {
            return names.entrySet().stream().filter(e -> e.getValue().equals(name))
                    .map(e -> statuses.get(e.getKey())).findFirst().orElseThrow();
        }

        @Override
        public Created create(UUID key, String name, Order order) {
            createKeys.add(key);
            if (createFailuresLeft-- > 0) {
                throw new UnavailableException("No answer from the order service after 3 attempts.", null);
            }
            UUID existing = idByKey.get(key);
            if (existing != null) {
                return new Created(server(existing), false);
            }
            UUID id = UUID.randomUUID();
            idByKey.put(key, id);
            names.put(id, name);
            statuses.put(id, "NOT_STARTED");
            contents.put(id, order);
            return new Created(server(id), true);
        }

        @Override public ServerOrder get(UUID id) { return server(id); }

        @Override
        public ServerOrder update(UUID id, Order order) {
            updates.add(order);
            contents.put(id, order);
            return server(id);
        }

        @Override
        public ServerOrder cancel(UUID id) {
            if (!statuses.get(id).equals("NOT_STARTED")) {
                throw new ApiException(409, "ORDER_ALREADY_STARTED",
                        "Order is " + statuses.get(id) + " and can no longer be changed.");
            }
            statuses.put(id, "CANCELLED");
            return server(id);
        }

        @Override
        public ServerOrder advance(UUID id) {
            statuses.put(id, switch (statuses.get(id)) {
                case "NOT_STARTED" -> "STARTED";
                case "STARTED" -> "READY_FOR_PICKUP";
                default -> "DELIVERED";
            });
            return server(id);
        }

        private ServerOrder server(UUID id) {
            List<ServerOrder.Line> lines = contents.get(id).items().stream()
                    .map(i -> new ServerOrder.Line(i.size(), i.quantity(), i.toppings(), "0.00", "0.00"))
                    .toList();
            return new ServerOrder(id, names.get(id), statuses.get(id), lines, List.of(),
                    "0.00", "0.00", "0.00", "0.00", "5.33");
        }
    }
}
