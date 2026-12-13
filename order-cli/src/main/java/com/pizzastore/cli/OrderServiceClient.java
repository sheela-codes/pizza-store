package com.pizzastore.cli;

import com.pizzastore.pricing.LineItem;
import com.pizzastore.pricing.Order;
import com.pizzastore.pricing.Tip;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Talks to the order service over HTTP, like an unreliable mobile client would have to.
 *
 * <p>Retries: each attempt times out after 3 seconds; up to 3 attempts, waiting 0.5 s then 1 s.
 * Only a timeout, a connection error or a 5xx is retried; a 4xx means the request itself is wrong.
 * Create is safe to retry because every attempt sends the same Idempotency-Key; get, list, update and
 * cancel are safe to repeat anyway. Advance is NOT retried: it is not safe to repeat (see the README).
 */
public class OrderServiceClient implements OrderApi {

    private final URI baseUri;
    private final Duration timeout;
    private final int maxAttempts;
    private final Duration firstBackoff;
    private final HttpClient http;
    private final JsonMapper json = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)   // ignore fields we don't show
            .build();

    public OrderServiceClient(URI baseUri, Duration timeout, int maxAttempts, Duration firstBackoff) {
        this.baseUri = baseUri;
        this.timeout = timeout;
        this.maxAttempts = maxAttempts;
        this.firstBackoff = firstBackoff;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    public static OrderServiceClient standard(URI baseUri) {
        return new OrderServiceClient(baseUri, Duration.ofSeconds(3), 3, Duration.ofMillis(500));
    }

    // ---------- request bodies (the service's JSON) ----------

    record ItemBody(String size, int quantity, List<String> toppings) { }

    record CreateBody(String name, List<ItemBody> items, List<String> promoCodes, String tipType, String tipValue) { }

    record UpdateBody(List<ItemBody> items, List<String> promoCodes, String tipType, String tipValue) { }

    record ErrorBody(String error, String message) { }

    // ---------- OrderApi ----------

    @Override
    public Created create(UUID idempotencyKey, String name, Order order) {
        Tipping tip = Tipping.of(order.tip());
        var body = new CreateBody(name, items(order), order.promoCodes(), tip.type(), tip.value());
        HttpRequest.Builder request = request("/orders")
                .header("Idempotency-Key", idempotencyKey.toString())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        HttpResponse<String> response = send(request, true);
        return new Created(read(response), response.statusCode() == 201);
    }

    @Override
    public ServerOrder get(UUID id) {
        return read(send(request("/orders/" + id).GET(), true));
    }

    @Override
    public ServerOrder update(UUID id, Order order) {
        Tipping tip = Tipping.of(order.tip());
        var body = new UpdateBody(items(order), order.promoCodes(), tip.type(), tip.value());
        return read(send(request("/orders/" + id)
                .PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))), true));
    }

    @Override
    public ServerOrder cancel(UUID id) {
        return read(send(request("/orders/" + id).DELETE(), true));
    }

    @Override
    public ServerOrder advance(UUID id) {
        return read(send(request("/orders/" + id + "/advance").POST(HttpRequest.BodyPublishers.noBody()), false));
    }

    @Override
    public List<ServerOrder> list(List<String> statuses) {
        String path = statuses.isEmpty() ? "/orders" : "/orders?status=" + String.join(",", statuses);
        return List.of(json.readValue(send(request(path).GET(), true).body(), ServerOrder[].class));
    }

    // ---------- HTTP with retries ----------

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(baseUri.resolve(path))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json");
    }

    private HttpResponse<String> send(HttpRequest.Builder builder, boolean retry) {
        HttpRequest request = builder.build();
        int attempts = retry ? maxAttempts : 1;
        Exception lastProblem = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 400) {
                    return response;
                }
                if (response.statusCode() < 500) {
                    throw apiError(response);                       // our mistake: don't retry
                }
                lastProblem = new IOException("The service answered " + response.statusCode() + ".");
            } catch (IOException e) {                               // includes timeouts
                lastProblem = e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new UnavailableException("Interrupted.", e);
            }
            if (attempt < attempts) {
                sleep(firstBackoff.multipliedBy(1L << (attempt - 1)));   // 0.5 s, then 1 s
            }
        }
        throw new UnavailableException("No answer from the order service at " + baseUri
                + " after " + attempts + (attempts == 1 ? " attempt." : " attempts."), lastProblem);
    }

    private ApiException apiError(HttpResponse<String> response) {
        try {
            ErrorBody error = json.readValue(response.body(), ErrorBody.class);
            return new ApiException(response.statusCode(), error.error(), error.message());
        } catch (JacksonException e) {
            return new ApiException(response.statusCode(), "HTTP_" + response.statusCode(), response.body());
        }
    }

    private ServerOrder read(HttpResponse<String> response) {
        return json.readValue(response.body(), ServerOrder.class);
    }

    private static List<ItemBody> items(Order order) {
        return order.items().stream()
                .map((LineItem item) -> new ItemBody(item.size(), item.quantity(), item.toppings()))
                .toList();
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** pricing-core's Tip as the API's tipType and tipValue. */
    private record Tipping(String type, String value) {
        static Tipping of(Tip tip) {
            return switch (tip) {
                case Tip.None none -> new Tipping(null, null);
                case Tip.Dollars dollars -> new Tipping("DOLLARS", BigDecimal.valueOf(dollars.amount().cents(), 2).toPlainString());
                case Tip.Percent percent -> new Tipping("PERCENT", percent.percent().toPlainString());
            };
        }
    }
}
