package com.shop.order.event;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

    // publishAndWait (step 9.1c): the caller learns whether Kafka has the event, because it can try again

    private static final OrderPaid ORDER_7_PAID = new OrderPaid(UUID.randomUUID(), Instant.parse("2026-11-13T14:05:09Z"),
            7L, "alice-id", "alice@example.com", List.of(new OrderPaid.Item(5L, "Clean Code", new BigDecimal("39.90"), 3)),
            new BigDecimal("119.70"));
    private static final OrderCancelled ORDER_8_CANCELLED =
            new OrderCancelled(UUID.randomUUID(), Instant.parse("2026-11-13T14:36:00Z"), 8L, "payment-expired");

    @Test
    void eachOutcomeGoesToItsOwnTopicWithTheOrderIdAsKey() {
        when(kafkaTemplate.send(any(), any(), any())).thenAnswer(call -> confirmed(call.getArgument(0)));

        orderEvents.publishAndWait(ORDER_7_PAID);
        orderEvents.publishAndWait(ORDER_8_CANCELLED);

        verify(kafkaTemplate).send("orders.paid", "7", ORDER_7_PAID);
        verify(kafkaTemplate).send("orders.cancelled", "8", ORDER_8_CANCELLED);
    }

    @Test
    void aSendThatThrowsFailsTheCaller() {
        when(kafkaTemplate.send(any(), any(), any())).thenThrow(new KafkaException("Send failed"));

        assertThatThrownBy(() -> orderEvents.publishAndWait(ORDER_7_PAID))
                .isInstanceOf(OrderEventNotPublishedException.class)
                .hasMessage("orders.paid for order 7 not confirmed");
    }

    @Test
    void aDeliveryThatFailsFailsTheCaller() {
        when(kafkaTemplate.send(any(), any(), any()))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("Failed to send")));

        assertThatThrownBy(() -> orderEvents.publishAndWait(ORDER_8_CANCELLED))
                .isInstanceOf(OrderEventNotPublishedException.class)
                .hasMessage("orders.cancelled for order 8 not confirmed");
    }

    // Kafka neither confirms nor refuses: after 5 seconds the caller stops waiting. @Timeout fails the test instead of
    // letting it hang, should the wait ever lose its limit
    @Test
    @Timeout(10)
    void noConfirmationWithinFiveSecondsFailsTheCaller() {
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(new CompletableFuture<>()); // never completes

        assertThatThrownBy(() -> orderEvents.publishAndWait(ORDER_7_PAID))
                .isInstanceOf(OrderEventNotPublishedException.class)
                .hasCauseInstanceOf(TimeoutException.class);
    }

    // What a real KafkaTemplate's future completes with once Kafka has stored the message
    private static CompletableFuture<SendResult<String, Object>> confirmed(String topic) {
        return CompletableFuture.completedFuture(new SendResult<>(new ProducerRecord<>(topic, "key", "value"),
                new RecordMetadata(new TopicPartition(topic, 1), 4, 0, 0, 1, 100)));
    }
}
