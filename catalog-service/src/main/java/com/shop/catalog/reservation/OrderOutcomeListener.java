package com.shop.catalog.reservation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

// Reads how order-service's orders end, and settles their reservations: paid -> the stock stays taken, cancelled ->
// it goes back. Two consumers in the group "catalog-service" (like order's PaymentEventsListener). What a method
// throws goes to the error handler in config/KafkaConfig: a pause and another try, or the dead letter topic
@Component
class OrderOutcomeListener {

    private static final Logger log = LoggerFactory.getLogger(OrderOutcomeListener.class);

    private final StockReservationService reservations;

    OrderOutcomeListener(StockReservationService reservations) {
        this.reservations = reservations;
    }

    @KafkaListener(topics = "orders.paid", groupId = "catalog-service")
    void onOrderPaid(OrderPaid event) {
        log.info("Received OrderPaid {} for order {}", event.eventId(), event.orderId());
        reservations.confirm(event.orderId());
    }

    @KafkaListener(topics = "orders.cancelled", groupId = "catalog-service")
    void onOrderCancelled(OrderCancelled event) {
        log.info("Received OrderCancelled {} for order {} ({})", event.eventId(), event.orderId(), event.reason());
        reservations.release(event.orderId());
    }
}
