package com.pizzastore.service;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP API as a client sees it: the whole service runs with a real (in-memory) H2 database,
 * and MockMvc sends requests without a network. Every test uses new orders, so tests don't interfere.
 */
@SpringBootTest
class OrderApiTest {

    /** The worked example: $33.56 - ILOVEPIZZA $3.36 + tax $1.96 + 15% tip $4.82 = $36.98. */
    private static final String EXAMPLE = """
            {"name": "Sheela",
             "items": [{"size": "large", "quantity": 2, "toppings": ["pepperoni", "bacon"]},
                       {"size": "small", "quantity": 1}],
             "promoCodes": ["ILOVEPIZZA"],
             "tipType": "PERCENT", "tipValue": "15"}""";

    private static final String ONE_SMALL = """
            {"name": "Sheela", "items": [{"size": "small", "quantity": 1}]}""";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    // 1
    @Test
    void createReturns201WithLocationAndServerComputedTotals() throws Exception {
        String body = create(UUID.randomUUID().toString(), EXAMPLE)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("NOT_STARTED"))
                .andExpect(jsonPath("$.items[0].unitPrice").value("14.28"))
                .andExpect(jsonPath("$.items[0].lineTotal").value("28.56"))
                .andExpect(jsonPath("$.subtotal").value("33.56"))
                .andExpect(jsonPath("$.discount").value("3.36"))
                .andExpect(jsonPath("$.tax").value("1.96"))
                .andExpect(jsonPath("$.tip").value("4.82"))
                .andExpect(jsonPath("$.total").value("36.98"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        mvc.perform(get("/orders/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value("36.98"));
    }

    @Test
    void createSetsLocationToTheNewOrder() throws Exception {
        ResultActions result = create(UUID.randomUUID().toString(), EXAMPLE).andExpect(status().isCreated());
        String id = JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
        result.andExpect(header().string("Location", "/orders/" + id));
    }

    // 2
    @Test
    void retryWithTheSameKeyReturnsTheOriginalOrderUnchanged() throws Exception {
        String key = UUID.randomUUID().toString();
        String id = idOf(create(key, EXAMPLE).andExpect(status().isCreated()));

        create(key, """
                {"name": "Someone else", "items": [{"size": "small", "quantity": 1}]}""")
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("Sheela"))
                .andExpect(jsonPath("$.total").value("36.98"));
    }

    // 3
    @Test
    void createRequiresAUuidIdempotencyKey() throws Exception {
        mvc.perform(post("/orders").contentType(APPLICATION_JSON).content(ONE_SMALL))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_ORDER"));
        create("not-a-uuid", ONE_SMALL)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_ORDER"));
    }

    // 4
    @Test
    void unknownFieldsAreRejected() throws Exception {
        String id = createOrder(ONE_SMALL);
        mvc.perform(put("/orders/" + id).contentType(APPLICATION_JSON).content("""
                        {"name": "New name", "items": [{"size": "small", "quantity": 1}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_ORDER"))
                .andExpect(jsonPath("$.message").value("Unknown field 'name'."));

        create(UUID.randomUUID().toString(), """
                {"name": "Sheela", "items": [{"size": "small", "quantity": 1}], "promocodes": ["SAVE5"]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown field 'promocodes'."));
    }

    // 5
    @Test
    void invalidOrdersAreRejectedByTheServer() throws Exception {
        String[] invalid = {
                """
                {"name": "Sheela", "items": [{"size": "large", "quantity": 1, "toppings": ["anchovies"]}]}""",
                """
                {"name": "Sheela", "items": []}""",
                """
                {"name": "Sheela", "items": [{"size": "large", "quantity": 2}], "promoCodes": ["SAVE5", "ILOVEPIZZA"]}""",
                """
                {"name": "", "items": [{"size": "small", "quantity": 1}]}""",
                """
                {"name": "Sheela", "items": [{"size": "small", "quantity": 21}]}""",
        };
        for (String body : invalid) {
            create(UUID.randomUUID().toString(), body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("INVALID_ORDER"));
        }
    }

    // 6
    @Test
    void getReturns404ForAnUnknownOrderAnd400ForABadId() throws Exception {
        mvc.perform(get("/orders/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("ORDER_NOT_FOUND"));
        mvc.perform(get("/orders/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_ORDER"));
    }

    // 7
    @Test
    void updateRecomputesTotalsAndIsRejectedOnceTheKitchenStarted() throws Exception {
        String id = createOrder(EXAMPLE);

        // Replace everything with one small pizza: $5.00 + 6.5% tax ($0.325, rounded to $0.33), no promo, no tip.
        update(id, """
                {"items": [{"size": "small", "quantity": 1}]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subtotal").value("5.00"))
                .andExpect(jsonPath("$.tax").value("0.33"))
                .andExpect(jsonPath("$.tip").value("0.00"))
                .andExpect(jsonPath("$.total").value("5.33"))
                .andExpect(jsonPath("$.promoCodes").isEmpty());

        advance(id).andExpect(status().isOk());
        update(id, ONE_SMALL_ITEMS)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ORDER_ALREADY_STARTED"));
    }

    private static final String ONE_SMALL_ITEMS = """
            {"items": [{"size": "small", "quantity": 1}]}""";

    // 8
    @Test
    void cancelIsAllowedOnlyBeforeTheKitchenStartsAndIsSafeToRepeat() throws Exception {
        String id = createOrder(ONE_SMALL);
        mvc.perform(delete("/orders/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(delete("/orders/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        update(id, ONE_SMALL_ITEMS)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ORDER_CANCELLED"));

        String started = createOrder(ONE_SMALL);
        advance(started);
        mvc.perform(delete("/orders/" + started))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ORDER_ALREADY_STARTED"));
    }

    // 9
    @Test
    void advanceFollowsTheLifecycleAndStopsAtDelivered() throws Exception {
        String id = createOrder(ONE_SMALL);
        advance(id).andExpect(jsonPath("$.status").value("STARTED"));
        advance(id).andExpect(jsonPath("$.status").value("READY_FOR_PICKUP"));
        advance(id).andExpect(jsonPath("$.status").value("DELIVERED"));
        advance(id)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ORDER_CANNOT_ADVANCE"));
    }

    // 10
    @Test
    void dollarTipDropsDigitsAfterTheCentsAndMoneyHasTwoDecimals() throws Exception {
        create(UUID.randomUUID().toString(), """
                {"name": "Sheela", "items": [{"size": "small", "quantity": 1}],
                 "tipType": "DOLLARS", "tipValue": "36.99887"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tip").value("36.99"))
                .andExpect(jsonPath("$.total").value("42.32")); // 5.00 + 0.33 tax + 36.99 tip
    }

    // 11: the restaurant's list
    @Test
    void listShowsOrdersNewestFirstAndFiltersByStatus() throws Exception {
        String older = createOrder(ONE_SMALL);
        Thread.sleep(20);                                // distinct creation times
        String newer = createOrder(ONE_SMALL);
        advance(newer);                                  // STARTED

        String all = mvc.perform(get("/orders")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        java.util.List<String> ids = JsonPath.read(all, "$[*].id");
        assertTrue(ids.indexOf(newer) >= 0 && ids.indexOf(newer) < ids.indexOf(older), "newest first: " + ids);

        String started = mvc.perform(get("/orders?status=STARTED")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        java.util.List<String> startedIds = JsonPath.read(started, "$[*].id");
        java.util.List<String> startedStatuses = JsonPath.read(started, "$[*].status");
        assertTrue(startedIds.contains(newer) && !startedIds.contains(older), startedIds.toString());
        assertTrue(startedStatuses.stream().allMatch("STARTED"::equals), startedStatuses.toString());

        String inProgress = mvc.perform(get("/orders?status=NOT_STARTED,STARTED,READY_FOR_PICKUP"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.List<String> inProgressIds = JsonPath.read(inProgress, "$[*].id");
        assertTrue(inProgressIds.contains(newer) && inProgressIds.contains(older), inProgressIds.toString());
    }

    @Test
    void listRejectsAnUnknownStatus() throws Exception {
        mvc.perform(get("/orders?status=PIZZA"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_ORDER"));
    }

    // ---------- helpers ----------

    private ResultActions create(String key, String body) throws Exception {
        return mvc.perform(post("/orders").header("Idempotency-Key", key).contentType(APPLICATION_JSON).content(body));
    }

    private String createOrder(String body) throws Exception {
        return idOf(create(UUID.randomUUID().toString(), body).andExpect(status().isCreated()));
    }

    private ResultActions update(String id, String body) throws Exception {
        return mvc.perform(put("/orders/" + id).contentType(APPLICATION_JSON).content(body));
    }

    private ResultActions advance(String id) throws Exception {
        return mvc.perform(post("/orders/" + id + "/advance"));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
