package com.shop.order;

import org.springframework.data.jpa.repository.JpaRepository;

// A repository for the aggregate root only. Items are saved, loaded and deleted through their order
public interface OrderRepository extends JpaRepository<Order, Long> {
}
