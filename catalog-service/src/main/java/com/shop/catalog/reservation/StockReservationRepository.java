package com.shop.catalog.reservation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockReservationRepository extends JpaRepository<StockReservation, Long> {

    // All rows of one order, in the order they were created (uses the index of the UNIQUE (order_id, product_id))
    List<StockReservation> findByOrderIdOrderById(long orderId);
}
