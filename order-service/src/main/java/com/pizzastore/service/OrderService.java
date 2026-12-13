package com.pizzastore.service;

import com.pizzastore.pricing.Order;
import com.pizzastore.pricing.PricingEngine;
import com.pizzastore.pricing.Quote;
import com.pizzastore.service.api.CreateOrderRequest;
import com.pizzastore.service.api.OrderResponse;
import com.pizzastore.service.api.UpdateOrderRequest;
import com.pizzastore.service.domain.OrderStatus;
import com.pizzastore.service.persistence.OrderEntity;
import com.pizzastore.service.persistence.OrderRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The order rules: create, read, update, cancel and advance.
 * Returns response objects built inside the transaction, never entities.
 */
@Service
public class OrderService {

    private final OrderRepository repository;
    private final PricingEngine pricing;
    private final OrderMapper mapper;
    private final TransactionTemplate tx;

    public OrderService(OrderRepository repository, PricingEngine pricing, OrderMapper mapper,
                        PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.pricing = pricing;
        this.mapper = mapper;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * Creates an order, or returns the existing one if this Idempotency-Key was already used.
     *
     * <p>Not @Transactional on purpose: the insert runs in its own transaction, so that if it fails
     * with a duplicate key (another request with the same key won the race), the fallback lookup
     * can run in a fresh transaction.
     */
    public CreateResult create(UUID idempotencyKey, CreateOrderRequest request) {
        // 1. A retry? Return the order created with this key, unchanged.
        Optional<OrderResponse> existing = findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return CreateResult.existing(existing.get());
        }

        // 2. Price it with pricing-core (also validates it).
        Order order = mapper.toPricingOrder(request.items(), request.promoCodes(), request.tipType(), request.tipValue());
        Quote quote = priceForSubmission(order);

        // 3. Insert in its own transaction; saveAndFlush sends the INSERT now, so a duplicate key fails here.
        try {
            OrderResponse created = tx.execute(status -> {
                OrderEntity entity = new OrderEntity(UUID.randomUUID(), idempotencyKey, request.name().trim());
                mapper.applyQuote(entity, order, quote);
                return mapper.toResponse(repository.saveAndFlush(entity));
            });
            return CreateResult.created(created);
        } catch (DataIntegrityViolationException e) {
            // 4. Lost the race: the same key was inserted by a request running at the same time.
            return findByIdempotencyKey(idempotencyKey)
                    .map(CreateResult::existing)
                    .orElseThrow(() -> e);
        }
    }

    @Transactional(readOnly = true)
    public OrderResponse get(UUID id) {
        return repository.findById(id).map(mapper::toResponse).orElseThrow(() -> new OrderNotFoundException(id));
    }

    /**
     * Restaurant view: the latest 100 orders, newest first, optionally only those with the given statuses.
     * Not authenticated (see the README): in a real system this would be for restaurant staff only.
     */
    @Transactional(readOnly = true)
    public List<OrderResponse> list(List<String> statuses) {
        List<OrderEntity> found = statuses == null || statuses.isEmpty()
                ? repository.findTop100ByOrderByCreatedAtDesc()
                : repository.findTop100ByStatusInOrderByCreatedAtDesc(parseStatuses(statuses));
        return found.stream().map(mapper::toResponse).toList();
    }

    private static Set<OrderStatus> parseStatuses(List<String> statuses) {
        Set<OrderStatus> parsed = EnumSet.noneOf(OrderStatus.class);
        for (String status : statuses) {
            try {
                parsed.add(OrderStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new InvalidOrderException("Unknown status '" + status.trim() + "'. Use one of: "
                        + Arrays.stream(OrderStatus.values()).map(Enum::name).collect(Collectors.joining(", ")) + ".");
            }
        }
        return parsed;
    }

    /** Replaces the items, promo codes and tip, and recomputes the totals. Only while NOT_STARTED. */
    @Transactional
    public OrderResponse update(UUID id, UpdateOrderRequest request) {
        OrderEntity entity = loadForChange(id);
        requireChangeable(entity);
        Order order = mapper.toPricingOrder(request.items(), request.promoCodes(), request.tipType(), request.tipValue());
        mapper.applyQuote(entity, order, priceForSubmission(order));
        return mapper.toResponse(entity);
    }

    /** Cancels the order while NOT_STARTED. Cancelling a cancelled order succeeds, so a retry is harmless. */
    @Transactional
    public OrderResponse cancel(UUID id) {
        OrderEntity entity = loadForChange(id);
        if (entity.getStatus() != OrderStatus.CANCELLED) {
            requireChangeable(entity);
            entity.setStatus(OrderStatus.CANCELLED);
        }
        return mapper.toResponse(entity);
    }

    /** The restaurant moves the order one step forward. Not possible from DELIVERED or CANCELLED. */
    @Transactional
    public OrderResponse advance(UUID id) {
        OrderEntity entity = loadForChange(id);
        OrderStatus next = entity.getStatus().next().orElseThrow(() -> new OrderConflictException(
                "ORDER_CANNOT_ADVANCE",
                "Order " + id + " is " + entity.getStatus() + " and cannot move forward."));
        entity.setStatus(next);
        return mapper.toResponse(entity);
    }

    /**
     * Loads with OPTIMISTIC_FORCE_INCREMENT (see OrderRepository.findForChange). If someone else changes
     * the order before this transaction commits, the commit fails with an optimistic locking error,
     * which the API turns into 409 ORDER_CHANGED_CONCURRENTLY.
     */
    private OrderEntity loadForChange(UUID id) {
        return repository.findForChange(id).orElseThrow(() -> new OrderNotFoundException(id));
    }

    private static void requireChangeable(OrderEntity entity) {
        if (entity.getStatus() == OrderStatus.CANCELLED) {
            throw new OrderConflictException("ORDER_CANCELLED",
                    "Order " + entity.getId() + " has been cancelled and can no longer be changed.");
        }
        if (!entity.getStatus().canBeChanged()) {
            throw new OrderConflictException("ORDER_ALREADY_STARTED",
                    "Order " + entity.getId() + " is " + entity.getStatus() + " and can no longer be changed.");
        }
    }

    private Optional<OrderResponse> findByIdempotencyKey(UUID key) {
        return tx.execute(status -> repository.findByIdempotencyKey(key).map(mapper::toResponse));
    }

    /** Validates (an order sent to the restaurant must not be empty) and prices it. */
    private Quote priceForSubmission(Order order) {
        try {
            pricing.validateForSubmission(order);
            return pricing.quote(order);
        } catch (IllegalArgumentException e) {
            throw new InvalidOrderException(e.getMessage());
        }
    }
}
