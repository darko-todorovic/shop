package com.shop.order;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// A repository for the aggregate root only. Items are saved, loaded and deleted through their order.
// Both "my orders" queries filter by customer, and show only orders that were placed (placed_at is set): never a
// draft (NEW), nor a draft the clean-up cancelled before it was placed (step 9.3)
public interface OrderRepository extends JpaRepository<Order, Long> {

    // Spring Data builds the query from the method name: ... where customer_id = ? and placed_at is not null, plus
    // ORDER BY, OFFSET and LIMIT from the Pageable, and a second query that counts all matches. The items are not loaded
    Page<Order> findByCustomerIdAndPlacedAtIsNotNull(String customerId, Pageable pageable);

    // ... where id = ? and customer_id = ? and placed_at is not null. Someone else's order, or one never placed, is
    // simply not found, exactly like an id that does not exist. @EntityGraph: the items come in the SAME query (a join)
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByIdAndCustomerIdAndPlacedAtIsNotNull(Long id, String customerId);

    // ... where customer_id = ? and idempotency_key = ?: this customer's checkout with this key, drafts included.
    // At most one, thanks to the unique constraint. With its items, to answer with the whole order again
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByCustomerIdAndIdempotencyKey(String customerId, UUID idempotencyKey);

    // ... where status = ? and created_at < ? order by created_at limit 100: the oldest drafts first, at most 100 per
    // run of the clean-up (step 9.3), so one run never loads an unbounded list. The rest wait for the next run.
    // Served by the partial index idx_orders_new_created_at (V5)
    List<Order> findTop100ByStatusAndCreatedAtBeforeOrderByCreatedAt(OrderStatus status, Instant createdBefore);
}
