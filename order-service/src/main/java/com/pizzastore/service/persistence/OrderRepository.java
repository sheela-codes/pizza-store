package com.pizzastore.service.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.pizzastore.service.domain.OrderStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Database access for orders. Spring Data writes the implementation. */
public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {

    /** The latest 100 orders, newest first (GET /orders). */
    List<OrderEntity> findTop100ByOrderByCreatedAtDesc();

    /** The latest 100 orders with one of these statuses, newest first (GET /orders?status=...). */
    List<OrderEntity> findTop100ByStatusInOrderByCreatedAtDesc(Collection<OrderStatus> statuses);

    /** Finds the order created with this Idempotency-Key, if any (used to answer a retried create). */
    Optional<OrderEntity> findByIdempotencyKey(UUID idempotencyKey);

    /**
     * Loads an order in order to change it (update, cancel, advance).
     *
     * <p>{@code @Version} on OrderEntity makes every save check that nobody else saved the order
     * since it was read (cancel vs. kitchen start: exactly one wins, the other gets 409).
     *
     * <p>The one gap {@code @Version} alone leaves: Hibernate only bumps the version if a column in
     * the {@code orders} row changes. A customer swaps pepperoni for sausage: both cost the same, so
     * the totals don't change. Only the toppings table changes, nothing in {@code orders}, so there
     * would be no version check and the swap could slip in after the kitchen started.
     * That is why {@code @Lock(OPTIMISTIC_FORCE_INCREMENT)} is used in addition to {@code @Version}:
     * Hibernate always bumps and checks the version when the transaction commits.
     */
    @Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
    @Query("select o from OrderEntity o where o.id = :id")
    Optional<OrderEntity> findForChange(@Param("id") UUID id);
}
