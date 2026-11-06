package com.shop.order;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

// A repository for the aggregate root only. Items are saved, loaded and deleted through their order.
// Both "my orders" queries filter by customer, and leave out one status: the drafts (NEW), which a customer never
// sees. OrderService passes OrderStatus.NEW as the "Not" value
public interface OrderRepository extends JpaRepository<Order, Long> {

    // Spring Data builds the query from the method name: ... where customer_id = ? and status <> ?, plus ORDER BY,
    // OFFSET and LIMIT from the Pageable, and a second query that counts all matches. The items are not loaded
    Page<Order> findByCustomerIdAndStatusNot(String customerId, OrderStatus status, Pageable pageable);

    // ... where id = ? and customer_id = ? and status <> ?. Someone else's order, or a draft, is simply not found,
    // exactly like an id that does not exist. @EntityGraph: the items come in the SAME query (a join)
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByIdAndCustomerIdAndStatusNot(Long id, String customerId, OrderStatus status);

    // ... where customer_id = ? and idempotency_key = ?: this customer's checkout with this key, drafts included.
    // At most one, thanks to the unique constraint. With its items, to answer with the whole order again
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByCustomerIdAndIdempotencyKey(String customerId, UUID idempotencyKey);
}
