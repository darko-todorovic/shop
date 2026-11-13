package com.shop.order.saga;

import com.shop.order.Order;
import com.shop.order.OrderNotFoundException;
import com.shop.order.OrderRepository;
import com.shop.order.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// What a payment's outcome does to its order: paid, or cancelled. Each event is handled in ONE transaction: load the
// order, change its status, and Hibernate sends the UPDATE at commit (dirty checking, no save() needed).
//
// Kafka delivers at least once, so the same event can arrive again (order stopped before it committed the offset,
// payment published it twice). An order that already has the status the event asks for has seen that event: it is a
// repeat, and nothing happens. Every other change goes through the order's state machine (Order.moveTo); a change
// it refuses throws, and the error handler moves the event to the dead letter topic, for a person to look at
@Service
class PaymentOutcomes {

    private static final Logger log = LoggerFactory.getLogger(PaymentOutcomes.class);

    private final OrderRepository orderRepository;

    PaymentOutcomes(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Transactional
    public void succeeded(PaymentSucceeded event) {
        Order order = find(event.orderId());
        if (order.getStatus() == OrderStatus.PAID) {
            log.info("Order {} is already PAID: PaymentSucceeded {} was delivered again, nothing to do",
                    order.getId(), event.eventId());
            return;
        }
        order.markPaid(); // NEW or CANCELLED: IllegalStateException
        log.info("Order {} is PAID", order.getId());
    }

    @Transactional
    public void failed(PaymentFailed event) {
        Order order = find(event.orderId());
        if (order.getStatus() == OrderStatus.CANCELLED) {
            log.info("Order {} is already CANCELLED: PaymentFailed {} was delivered again, nothing to do",
                    order.getId(), event.eventId());
            return;
        }
        order.cancel(); // PAID: IllegalStateException
        log.info("Order {} is CANCELLED: its payment failed ({})", order.getId(), event.reason());
    }

    // An event for an order that does not exist cannot work however often it is tried: dead letter topic
    private Order find(Long orderId) {
        return orderRepository.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }
}
