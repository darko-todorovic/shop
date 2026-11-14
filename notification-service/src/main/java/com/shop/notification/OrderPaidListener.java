package com.shop.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

// Reads OrderPaid and emails the customer. Its consumer group, "notification-service", is a group of its own: catalog
// reads the SAME topic in the group "catalog-service". Kafka keeps one committed offset per group, so each group gets
// every event, and the two services never take events away from each other (within one group, each event goes to
// ONE instance). A third service could start reading orders.paid tomorrow, without order knowing.
//
// Kafka delivers at least once, and a service without a database cannot remember which events it has handled: an
// event delivered again (notification stopped before it committed the offset) sends the email again. A second copy
// of a confirmation is harmless; services that CHANGE data deduplicate (step 10.3)
@Component
class OrderPaidListener {

    private static final Logger log = LoggerFactory.getLogger(OrderPaidListener.class);

    private final OrderConfirmations confirmations;

    OrderPaidListener(OrderConfirmations confirmations) {
        this.confirmations = confirmations;
    }

    @KafkaListener(topics = "orders.paid", groupId = "notification-service")
    void onOrderPaid(OrderPaid event) {
        if (event.customerEmail() == null || event.customerEmail().isBlank()) {
            // Not a failure to retry or to move aside: there is nobody to write to (an order placed before step 9.4)
            log.warn("Order {} was paid, but has no email address: no confirmation sent", event.orderId());
            return;
        }
        log.info("Sending the confirmation for order {} to {}", event.orderId(), event.customerEmail());
        confirmations.send(event);
        log.info("Confirmation for order {} sent", event.orderId());
    }
}
