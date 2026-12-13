package com.pizzastore.cli;

import com.pizzastore.pricing.LineItem;
import com.pizzastore.pricing.Order;
import com.pizzastore.pricing.Tip;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The retry policy against a small local HTTP server that misbehaves on purpose.
 * Timeouts are short (300 ms) so the tests stay fast.
 */
class OrderServiceClientTest {

    private static final String ORDER_JSON = """
            {"id": "%s", "name": "Sheela", "status": "NOT_STARTED", "items": [], "promoCodes": [],
             "subtotal": "5.00", "discount": "0.00", "tax": "0.33", "tip": "0.00", "total": "5.33",
             "createdAt": "2026-12-13T20:00:00Z"}""".formatted(UUID.randomUUID());

    private static final Order SMALL = new Order(List.of(new LineItem("small", 1, List.of())), List.of(), Tip.NONE);

    private HttpServer server;
    private OrderServiceClient client;
    private final AtomicInteger calls = new AtomicInteger();
    private final List<String> keys = new CopyOnWriteArrayList<>();
    private volatile Responder responder;

    interface Responder {
        void respond(HttpExchange exchange, int call) throws Exception;
    }

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());   // a slow answer must not block the next attempt
        server.createContext("/orders", exchange -> {
            int call = calls.incrementAndGet();
            String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            if (key != null) {
                keys.add(key);
            }
            try {
                responder.respond(exchange, call);
            } catch (Exception e) {
                // the client gave up on this attempt (timeout); nothing to do
            } finally {
                exchange.close();
            }
        });
        server.start();
        client = new OrderServiceClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                Duration.ofMillis(300), 3, Duration.ofMillis(10));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void createRetriesServerErrorsWithTheSameKey() {
        responder = (exchange, call) -> send(exchange, call < 3 ? 500 : 201, call < 3 ? "oops" : ORDER_JSON);

        OrderApi.Created result = client.create(UUID.randomUUID(), "Sheela", SMALL);

        assertTrue(result.created());
        assertEquals("5.33", result.order().total());
        assertEquals(3, calls.get());
        assertEquals(3, keys.size());
        assertEquals(1, keys.stream().distinct().count(), "every attempt sends the same Idempotency-Key");
    }

    @Test
    void createRetriesAfterATimeout() {
        responder = (exchange, call) -> {
            if (call == 1) {
                Thread.sleep(800);                       // longer than the 300 ms timeout
            }
            send(exchange, 200, ORDER_JSON);             // 200: the service already had the order
        };

        OrderApi.Created result = client.create(UUID.randomUUID(), "Sheela", SMALL);

        assertFalse(result.created());
        assertEquals(2, calls.get());
    }

    @Test
    void aRejectedRequestIsNotRetried() {
        responder = (exchange, call) -> send(exchange, 400,
                "{\"error\": \"INVALID_ORDER\", \"message\": \"Item 1: unknown topping 'anchovies'.\"}");

        var error = assertThrows(OrderApi.ApiException.class, () -> client.create(UUID.randomUUID(), "Sheela", SMALL));

        assertEquals("INVALID_ORDER", error.code());
        assertEquals(1, calls.get());
    }

    @Test
    void advanceIsNotRetried() {
        responder = (exchange, call) -> send(exchange, 500, "oops");

        assertThrows(OrderApi.UnavailableException.class, () -> client.advance(UUID.randomUUID()));
        assertEquals(1, calls.get(), "advance is not safe to repeat, so it is sent once");
    }

    @Test
    void givesUpAfterThreeAttempts() {
        responder = (exchange, call) -> send(exchange, 503, "busy");

        assertThrows(OrderApi.UnavailableException.class, () -> client.get(UUID.randomUUID()));
        assertEquals(3, calls.get());
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
