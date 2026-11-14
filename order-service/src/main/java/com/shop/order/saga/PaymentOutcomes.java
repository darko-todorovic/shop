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
// status, record order's event in the outbox, commit (Hibernate sends the UPDATE then: dirty checking, no save()
// needed). The order's change and its event are committed together, or neither (step 10.1); OutboxRelay sends the
// event to Kafka afterwards, and Kafka being away no longer affects this transaction.
//
// Kafka delivers at least once, and payment's outbox may send an event twice, so the same payment event can arrive
// again. First check (step 10.3): its eventId in processed_event. Already there: a repeat, nothing happens, nothing is
// published again. Second check: an order that already has the status the event asks for (a DIFFERENT event with the
// same outcome) changes nothing either. Every other change goes through the order's state machine (Order.moveTo); a
// change it refuses throws, and the error handler moves the event to the dead letter topic, for a person to look at.
// Whatever throws rolls the whole transaction back, the event's id in processed_event included: a retry, or a person
// replaying the dead letter, handles it as new
@Service
class PaymentOutcomes {

    private static final Logger log = LoggerFactory.getLogger(PaymentOutcomes.class);

    private final OrderRepository orderRepository;
    private final OrderEvents orderEvents;
    private final ProcessedEvents processedEvents;

    PaymentOutcomes(OrderRepository orderRepository, OrderEvents orderEvents, ProcessedEvents processedEvents) {
        this.orderRepository = orderRepository;
        this.orderEvents = orderEvents;
        this.processedEvents = processedEvents;
    }

    @Transactional
    public void succeeded(PaymentSucceeded event) {
        if (!processedEvents.firstTime(event.eventId())) {
            log.info("PaymentSucceeded {} for order {} was already handled: delivered again, nothing to do",
                    event.eventId(), event.orderId());
            return;
        }
        Order order = find(event.orderId());
        if (order.getStatus() == OrderStatus.PAID) {
            log.info("Order {} is already PAID: PaymentSucceeded {} changes nothing", order.getId(), event.eventId());
            return;
        }
        order.markPaid(); // NEW or CANCELLED: IllegalStateException
        orderEvents.publish(new OrderPaid(eventIdFor("order-paid", event.eventId()), event.occurredAt(),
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
        if (!processedEvents.firstTime(event.eventId())) {
            log.info("PaymentFailed {} for order {} was already handled: delivered again, nothing to do",
                    event.eventId(), event.orderId());
            return;
        }
        Order order = find(event.orderId());
        if (order.getStatus() == OrderStatus.CANCELLED) {
            log.info("Order {} is already CANCELLED: PaymentFailed {} changes nothing", order.getId(),
                    event.eventId());
            return;
        }
        order.cancel(); // PAID: IllegalStateException
        orderEvents.publish(new OrderCancelled(eventIdFor("order-cancelled", event.eventId()),
                event.occurredAt(), order.getId(), "payment-" + event.reason()));
        log.info("Order {} is CANCELLED: its payment failed ({})", order.getId(), event.reason());
    }

    // order's event id for the payment event that caused it: always the same UUID for the same payment event (a
    // name-based UUID, computed instead of drawn at random, like payment's own PaymentEvents.eventIdFor)
    static UUID eventIdFor(String kind, UUID paymentEventId) {
        return UUID.nameUUIDFromBytes((kind + ":" + paymentEventId).getBytes(StandardCharsets.UTF_8));
    }

    // An event for an order that does not exist cannot work however often it is tried: dead letter topic
    private Order find(Long orderId) {
        return orderRepository.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }
}
