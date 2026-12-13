package com.pizzastore.service.domain;

import java.util.Optional;

/**
 * Where an order is in its life. Stored in the database by name ("NOT_STARTED"), not by number.
 *
 * <pre>
 * NOT_STARTED -> STARTED -> READY_FOR_PICKUP -> DELIVERED
 * NOT_STARTED -> CANCELLED
 * </pre>
 * DELIVERED and CANCELLED are terminal.
 */
public enum OrderStatus {
    NOT_STARTED,
    STARTED,
    READY_FOR_PICKUP,
    DELIVERED,
    CANCELLED;

    /** The status after the restaurant advances the order; empty when there is no next step. */
    public Optional<OrderStatus> next() {
        return switch (this) {
            case NOT_STARTED -> Optional.of(STARTED);
            case STARTED -> Optional.of(READY_FOR_PICKUP);
            case READY_FOR_PICKUP -> Optional.of(DELIVERED);
            case DELIVERED, CANCELLED -> Optional.empty();
        };
    }

    /** The customer can update or cancel only before the kitchen starts. */
    public boolean canBeChanged() {
        return this == NOT_STARTED;
    }
}
