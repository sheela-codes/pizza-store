package com.pizzastore.service;

import com.pizzastore.service.api.CreateOrderRequest;
import com.pizzastore.service.api.LineItemRequest;
import com.pizzastore.service.domain.OrderStatus;
import com.pizzastore.service.persistence.LineItemEntity;
import com.pizzastore.service.persistence.OrderEntity;
import com.pizzastore.service.persistence.OrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The races. Tests 12 and 13 run the steps in a fixed order (not timing luck), so they never flake:
 * the customer reads the order, the kitchen advances it in another transaction, then the customer saves.
 */
@SpringBootTest
class OrderConcurrencyTest {

    @Autowired
    private OrderService service;

    @Autowired
    private OrderRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    // 11
    @Test
    void concurrentCreatesWithTheSameKeyMakeExactlyOneOrder() throws Exception {
        UUID key = UUID.randomUUID();
        long ordersBefore = repository.count();
        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<CreateResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    go.await();                                   // all threads start together
                    return service.create(key, largePepperoni());
                }));
            }
            go.countDown();
            List<CreateResult> results = new ArrayList<>();
            for (Future<CreateResult> future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }

            assertEquals(1, results.stream().filter(CreateResult::created).count(), "exactly one request creates");
            assertEquals(1, results.stream().map(r -> r.order().id()).distinct().count(), "everyone gets the same order");
            assertEquals(ordersBefore + 1, repository.count(), "one row in the database");
        } finally {
            pool.shutdownNow();
        }
    }

    // 12
    @Test
    void cancelRacingTheKitchenStart_exactlyOneWins() {
        UUID id = service.create(UUID.randomUUID(), largePepperoni()).order().id();

        assertThrows(OptimisticLockingFailureException.class, () -> inTransaction(() -> {
            OrderEntity customersCopy = repository.findForChange(id).orElseThrow();  // customer reads: NOT_STARTED
            inAnotherThread(() -> service.advance(id));                               // kitchen starts it, commits
            customersCopy.setStatus(OrderStatus.CANCELLED);                           // customer cancels (stale read)
        }));                                                                          // commit: version changed -> fails

        assertEquals("STARTED", service.get(id).status(), "the kitchen won; the order was not cancelled");
    }

    // 13
    @Test
    void samePriceToppingSwapRacingTheKitchenStartIsAlsoCaught() {
        UUID id = service.create(UUID.randomUUID(), largePepperoni()).order().id();

        assertThrows(OptimisticLockingFailureException.class, () -> inTransaction(() -> {
            OrderEntity customersCopy = repository.findForChange(id).orElseThrow();
            inAnotherThread(() -> service.advance(id));
            // Pepperoni -> sausage: both basic toppings, same price, so nothing in the orders row changes.
            // Only @Lock(OPTIMISTIC_FORCE_INCREMENT) makes this save check the version.
            LineItemEntity old = customersCopy.getLineItems().get(0);
            customersCopy.replaceLineItems(List.of(new LineItemEntity("large", 1, List.of("sausage"),
                    old.getUnitPriceCents(), old.getLineTotalCents())));
        }));

        var order = service.get(id);
        assertEquals("STARTED", order.status());
        assertEquals(List.of("pepperoni"), order.items().get(0).toppings(), "the swap did not slip in after the start");
    }

    // ---------- helpers ----------

    private static CreateOrderRequest largePepperoni() {
        return new CreateOrderRequest("Sheela",
                List.of(new LineItemRequest("large", 1, List.of("pepperoni"))), List.of(), null, null);
    }

    private void inTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }

    /** Runs in a separate thread, so it gets its own transaction (the same thread would join ours). */
    private static void inAnotherThread(Callable<?> work) {
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            other.submit(work).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            other.shutdownNow();
        }
    }
}
