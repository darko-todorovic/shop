package com.shop.order;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

// A repository for the aggregate root only. Items are saved, loaded and deleted through their order.
// Both queries filter by customer: a customer's orders are found only together with the customer's id
public interface OrderRepository extends JpaRepository<Order, Long> {

    // Spring Data builds the query from the method name: ... where customer_id = ?, plus ORDER BY, OFFSET and LIMIT
    // from the Pageable, and a second query that counts all of the customer's orders. The items are not loaded
    Page<Order> findByCustomerId(String customerId, Pageable pageable);

    // ... where id = ? and customer_id = ?. Someone else's order is simply not found, exactly like an id that does
    // not exist. @EntityGraph: the items come in the SAME query (a join), not in a second one when first used
    @EntityGraph(attributePaths = "items")
    Optional<Order> findByIdAndCustomerId(Long id, String customerId);
}
