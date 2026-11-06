package com.shop.order.event;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// A plain unit test: KafkaTemplate is a Mockito mock that fails the two ways a real one fails when Kafka is down
// (measured with a real producer before writing this class). Sending to a real Kafka is tested in step 7.5
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class OrderEventsTest {

    private static final OrderPlaced ORDER_7 = new OrderPlaced(7L, "alice-id", List.of(new OrderPlaced.Item(5L, 3)));

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
    private final OrderEvents orderEvents = new OrderEvents(kafkaTemplate);

    @Test
    void sendsToOrdersPlacedWithTheOrderIdAsKey() {
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(new CompletableFuture<>()); // not confirmed yet

        orderEvents.publish(ORDER_7);

        verify(kafkaTemplate).send("orders.placed", "7", ORDER_7);
    }

    // Kafka was never reachable: send() waited max.block.ms for it, then threw on the caller's thread
    @Test
    void aSendThatThrowsDoesNotReachTheCaller(CapturedOutput log) {
        when(kafkaTemplate.send(any(), any(), any())).thenThrow(new KafkaException("Send failed"));

        assertThatCode(() -> orderEvents.publish(ORDER_7)).doesNotThrowAnyException();

        assertThat(log).contains("OrderPlaced for order 7 was not sent, so the customer's cart is not emptied: Send failed");
    }

    // Kafka went down after it was reachable: send() returned at once, and the delivery failed later
    @Test
    void aDeliveryThatFailsLaterIsLogged(CapturedOutput log) {
        when(kafkaTemplate.send(any(), any(), any()))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("Failed to send")));

        assertThatCode(() -> orderEvents.publish(ORDER_7)).doesNotThrowAnyException();

        assertThat(log).contains("OrderPlaced for order 7 was not sent, so the customer's cart is not emptied: Failed to send");
    }
}
