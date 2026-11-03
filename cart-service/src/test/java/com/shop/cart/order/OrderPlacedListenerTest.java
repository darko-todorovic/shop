package com.shop.cart.order;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

// A plain unit test: the listener method is called directly with a ConsumerRecord, the object Spring would hand it
// for a message from Kafka. Reading real messages from Kafka is tested in step 7.5
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class OrderPlacedListenerTest {

    private final OrderPlacedListener listener = new OrderPlacedListener();

    @Test
    void logsTheEvent(CapturedOutput log) {
        OrderPlaced event = new OrderPlaced(42L, "alice-id", List.of(new OrderPlaced.Item(5L), new OrderPlaced.Item(6L)));

        listener.onOrderPlaced(new ConsumerRecord<>("orders.placed", 2, 7L, "42", event));

        assertThat(log).contains("Received OrderPlaced for order 42 (customer alice-id, 2 products) from partition 2, offset 7");
    }

    // What Kafka UI sends when the value field is left empty: a key, and no value at all
    @Test
    void aMessageWithoutAValueIsSkipped(CapturedOutput log) {
        assertThatCode(() -> listener.onOrderPlaced(new ConsumerRecord<>("orders.placed", 0, 0L, "999", null)))
                .doesNotThrowAnyException();

        assertThat(log).contains("Skipped a message without a value in partition 0, offset 0");
    }
}
