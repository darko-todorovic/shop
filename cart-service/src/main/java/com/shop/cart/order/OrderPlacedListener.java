package com.shop.cart.order;

import com.shop.cart.CartService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.util.List;

// Reads order-service's OrderPlaced events and takes the ordered products out of the customer's cart
@Component
class OrderPlacedListener {

    private static final Logger log = LoggerFactory.getLogger(OrderPlacedListener.class);

    private final CartService cartService;

    OrderPlacedListener(CartService cartService) {
        this.cartService = cartService;
    }

    // Spring starts a consumer for this method when the application starts. It joins the consumer group
    // "cart-service": every running cart instance joins the same group, so Kafka shares the topic's partitions out
    // among them, and each message is handled by ONE instance. The consumer polls Kafka in a loop on its own thread,
    // and calls this method once per message. Once the method has returned for every message of one poll, Spring
    // commits the offset: Kafka remembers how far the group has got, so a restarted cart continues from there.
    //
    // The parameter is the message's value, converted from JSON into cart's OrderPlaced (config/KafkaConfig).
    // A message that cannot be converted (broken JSON, no value at all) never gets here: it goes to the dead letter
    // topic. The partition and offset come from the message's headers
    @KafkaListener(topics = "orders.placed", groupId = "cart-service")
    void onOrderPlaced(OrderPlaced event,
                       @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                       @Header(KafkaHeaders.OFFSET) long offset) {
        log.info("Received OrderPlaced for order {} (customer {}, {} products) from partition {}, offset {}",
                event.orderId(), event.customerId(), event.items().size(), partition, offset);

        // Only the ordered products leave the cart. Whatever the customer added after checking out stays in it,
        // which matters when the event arrives late (Kafka or cart was down for a while). Kafka may deliver an event
        // more than once (for example when cart stops before committing the offset); removing products that are
        // already gone does nothing, so handling it twice is harmless
        List<Long> productIds = event.items().stream().map(OrderPlaced.Item::productId).toList();
        cartService.removeItems(event.customerId(), productIds);
        log.info("Removed products {} of order {} from the cart of customer {}",
                productIds, event.orderId(), event.customerId());
    }
}
