package com.shop.cart.order;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

// Reads order-service's OrderPlaced events. For now it only logs them; step 7.3b empties the cart
@Component
class OrderPlacedListener {

    private static final Logger log = LoggerFactory.getLogger(OrderPlacedListener.class);

    // Spring starts a consumer for this method when the application starts. It joins the consumer group
    // "cart-service": every running cart instance joins the same group, so Kafka shares the topic's partitions out
    // among them, and each message is handled by ONE instance. The consumer polls Kafka in a loop on its own thread,
    // and calls this method once per message. Once the method has returned for every message of one poll, Spring
    // commits the offset: Kafka remembers how far the group has got, so a restarted cart continues from there
    @KafkaListener(topics = "orders.placed", groupId = "cart-service")
    void onOrderPlaced(ConsumerRecord<String, OrderPlaced> record) {
        // A ConsumerRecord is the message as Kafka delivers it: where it was (topic, partition, offset), its key,
        // and its value, already turned from JSON into cart's OrderPlaced (spring.kafka.consumer.* settings)
        OrderPlaced event = record.value();
        if (event == null) {
            // A message with no value at all (for example sent by hand from Kafka UI with an empty value field): the
            // JSON deserializer turns "no bytes" into null. There is nothing to handle, and trying again cannot change
            // that, so it is skipped with a warning instead of failing 10 times. Step 7.4 keeps such messages in a
            // dead letter topic instead of only logging them
            log.warn("Skipped a message without a value in partition {}, offset {}", record.partition(), record.offset());
            return;
        }
        log.info("Received OrderPlaced for order {} (customer {}, {} products) from partition {}, offset {}",
                event.orderId(), event.customerId(), event.items().size(), record.partition(), record.offset());
    }
}
