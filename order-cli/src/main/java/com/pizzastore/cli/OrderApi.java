package com.pizzastore.cli;

import com.pizzastore.pricing.Order;

import java.util.List;
import java.util.UUID;

/** The order service, as the CLI uses it. OrderServiceClient talks HTTP; tests use a fake. */
public interface OrderApi {

    /** created is false when the service already had an order with this key (an earlier submit got through). */
    record Created(ServerOrder order, boolean created) { }

    Created create(UUID idempotencyKey, String name, Order order);

    ServerOrder get(UUID id);

    ServerOrder update(UUID id, Order order);

    ServerOrder cancel(UUID id);

    ServerOrder advance(UUID id);

    /** Restaurant side: the latest orders, newest first; only those with these statuses if any are given. */
    List<ServerOrder> list(List<String> statuses);

    /** The service answered with an error (4xx): our request was wrong, so retrying would not help. */
    class ApiException extends RuntimeException {
        private final int status;
        private final String code;

        public ApiException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public int status() { return status; }
        public String code() { return code; }
    }

    /** No answer after every attempt (timeouts, connection errors or 5xx). The request may or may not have arrived. */
    class UnavailableException extends RuntimeException {
        public UnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
