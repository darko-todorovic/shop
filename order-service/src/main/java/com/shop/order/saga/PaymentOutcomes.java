package com.shop.order.saga;

import com.shop.order.Order;
import com.shop.order.OrderNotFoundException;
import com.shop.order.OrderRepository;
import com.shop.order.OrderStatus;
import com.shop.order.event.OrderCancelled;
import com.shop.order.event.OrderEvents;
import com.shop.order.event.OrderPaid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

// What a payment's outcome does to its order: paid, or cancelled, and order's own event about it for the next
// services (catalog, notification). Each payment event is handled in ONE transaction: load the order, change its
// status, publish order's event and wait until Kafka has it, and only then commit (Hibernate sends the UPDATE then:
// dirty checking, no save() needed). If Kafka does not confirm, OrderEventNotPublishedException rolls the new status
// back, and the error handler tries the payment event again: the order changes and its event is published together,
// or neither. Almost: when the commit itself fails after Kafka's confirmation, the event is published again on the
// next try. It has the same eventId then, so the consumers can tell (step 10.3); the outbox closes this gap (10.1).
//
// Kafka delivers at least once, so the same payment event can arrive again (order stopped before it committed the
// offset). An order that already has the status the event asks for has seen that event: it is a repeat, and nothing
// happens, nothing is published again. Every other change goes through the order's state machine (Order.moveTo); a
// change it refuses throws, and the error handler moves the event to the dead letter topic, for a person to look at
@Service
class PaymentOutcomes {

    private static final Logger log = LoggerFactory.getLogger(PaymentOutcomes.class);

    private final OrderRepository orderRepository;
    private final OrderEvents orderEvents;

    PaymentOutcomes(OrderRepository orderRepository, OrderEvents orderEvents) {
        this.orderRepository = orderRepository;
        this.orderEvents = orderEvents;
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
        orderEvents.publishAndWait(new OrderPaid(eventIdFor("order-paid", event.eventId()), event.occurredAt(),
                order.getId(), order.getCustomerId(), order.getCustomerEmail(),
                order.getItems().stream()
                        .map(item -> new OrderPaid.Item(item.getProductId(), item.getProductName(),
                                item.getUnitPrice(), item.getQuantity()))
                        .toList(),
                order.getTotal()));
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
        orderEvents.publishAndWait(new OrderCancelled(eventIdFor("order-cancelled", event.eventId()),
                event.occurredAt(), order.getId(), "payment-" + event.reason()));
        log.info("Order {} is CANCELLED: its payment failed ({})", order.getId(), event.reason());
    }

    // order's event id for the payment event that caused it: always the same UUID for the same payment event (a
    // name-based UUID, computed instead of drawn at random, like payment's own PaymentEvents.eventIdFor). When the
    // payment event is handled again after a failure, order's event is published again with the SAME id
    static UUID eventIdFor(String kind, UUID paymentEventId) {
        return UUID.nameUUIDFromBytes((kind + ":" + paymentEventId).getBytes(StandardCharsets.UTF_8));
    }

    // An event for an order that does not exist cannot work however often it is tried: dead letter topic
    private Order find(Long orderId) {
        return orderRepository.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }
}
