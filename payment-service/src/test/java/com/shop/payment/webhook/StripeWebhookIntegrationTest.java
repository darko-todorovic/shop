package com.shop.payment.webhook;

import com.shop.payment.Payment;
import com.shop.payment.PaymentRepository;
import com.shop.payment.PaymentStatus;
import com.shop.payment.TestcontainersConfiguration;
import com.shop.payment.event.OutboxEvent;
import com.shop.payment.event.OutboxRepository;
import com.shop.payment.event.PaymentEvents;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.test.json.JsonContent;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.kafka.KafkaContainer;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// POST /webhooks/stripe with webhooks signed the way Stripe signs them: the test computes the signature itself
// (sign() below), so it also shows exactly how the check works. No token anywhere: Stripe has none.
// First the signature, then what a genuine event does: to a payment in a real Postgres, and in a real Kafka
// (PaymentSucceeded, PaymentFailed), at most once per event.
// The webhook secret is set here, so a real STRIPE_WEBHOOK_SECRET on this machine cannot get in the way.
// Every handling test uses its own payment and its own event id (the tables and topics keep earlier tests' data)
@SpringBootTest(properties = "stripe.webhook-secret=" + StripeWebhookIntegrationTest.WEBHOOK_SECRET)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class StripeWebhookIntegrationTest {

    static final String WEBHOOK_SECRET = "whsec_test-secret";

    // A checkout.session.completed event as Stripe sends it, cut down to the fields that matter here. Its page
    // (cs_test_a1) belongs to no payment. "created": when Stripe created the event, in seconds since 1970
    private static final String PAGE_PAID = """
            {"id": "evt_test_1", "object": "event", "type": "checkout.session.completed", "created": 1731150000,
             "data": {"object": {"id": "cs_test_a1", "object": "checkout.session", "payment_status": "paid",
                                 "metadata": {"orderId": "41"}}}}
            """;

    // Different order ids for every payment the tests create (the column is UNIQUE)
    private static final AtomicLong NEXT_ORDER_ID = new AtomicLong(700);

    @Autowired
    MockMvcTester mvc;

    @Autowired
    PaymentRepository payments;

    // Plain SQL, to look at stripe_event itself
    @Autowired
    JdbcClient jdbc;

    // Spring Boot's factory for Kafka consumers (key and value as plain text): the test reads the payment topics
    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    // The test Kafka itself, so a test can pause it
    @Autowired
    KafkaContainer kafka;

    // payment's outbox: what the webhook recorded, sent or not
    @Autowired
    OutboxRepository outbox;

    // ----- The signature -----

    @Test
    void aWebhookSignedWithOurSecretIsAccepted(CapturedOutput log) {
        assertThat(deliver(PAGE_PAID, sign(PAGE_PAID, WEBHOOK_SECRET, Instant.now())))
                .hasStatusOk();

        assertThat(log).contains("Stripe event evt_test_1 (checkout.session.completed)");
    }

    // Someone who knows our address but not the secret: "order 41 is paid", without paying
    @Test
    void aWebhookSignedWithAnotherSecretIsRejected(CapturedOutput log) {
        assertThat(deliver(PAGE_PAID, sign(PAGE_PAID, "whsec_guessed", Instant.now())))
                .hasStatus(HttpStatus.BAD_REQUEST);

        assertThat(log).contains("Rejected a webhook").doesNotContain("Stripe event evt_test_1");
    }

    // A real Stripe signature, but the body was changed on the way: the signature no longer matches
    @Test
    void aChangedWebhookIsRejected() {
        String signature = sign(PAGE_PAID, WEBHOOK_SECRET, Instant.now());
        String changed = PAGE_PAID.replace("\"orderId\": \"41\"", "\"orderId\": \"42\"");

        assertThat(deliver(changed, signature)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // A real, unchanged webhook from 10 minutes ago, recorded and sent again: older than the 5 minutes allowed
    @Test
    void anOldWebhookIsRejected() {
        String tenMinutesAgo = sign(PAGE_PAID, WEBHOOK_SECRET, Instant.now().minusSeconds(600));

        assertThat(deliver(PAGE_PAID, tenMinutesAgo)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aWebhookWithoutSignatureIsRejected() {
        assertThat(mvc.post().uri("/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(PAGE_PAID))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    // ----- What a genuine event does -----

    @Test
    void aPaidPageMakesThePaymentSucceed() {
        Payment payment = aWaitingPayment();
        String stripeEventId = "evt_" + UUID.randomUUID();

        assertThat(deliverSigned(event(stripeEventId, "checkout.session.completed", payment, "paid"))).hasStatusOk();

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.SUCCEEDED);
        // ...and the rest of the shop is told, keyed by the order's id. Its eventId comes from Stripe's event id,
        // occurredAt is when Stripe created its event (1731150000 = 2024-11-09T11:00:00Z)
        List<ConsumerRecord<String, String>> events = publishedFor(payment, "payments.succeeded");
        assertThat(events).hasSize(1);
        assertThat(new JsonContent(events.getFirst().value())).isLenientlyEqualTo("""
                {"eventId": "%s", "occurredAt": "2024-11-09T11:00:00Z",
                 "orderId": %d, "paymentId": %d, "amount": 44.99, "currency": "EUR"}
                """.formatted(PaymentEvents.eventIdFor(stripeEventId), payment.getOrderId(), payment.getId()));
    }

    @Test
    void anExpiredPageMakesThePaymentFail() {
        Payment payment = aWaitingPayment();

        assertThat(deliverSigned(event("checkout.session.expired", payment, "unpaid"))).hasStatusOk();

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.FAILED);
        List<ConsumerRecord<String, String>> events = publishedFor(payment, "payments.failed");
        assertThat(events).hasSize(1);
        assertThat(new JsonContent(events.getFirst().value())).isLenientlyEqualTo("""
                {"orderId": %d, "reason": "expired"}
                """.formatted(payment.getOrderId()));
    }

    // Stripe delivers at least once: the same event (same id) again. It is acknowledged, and handled only once:
    // a second "succeeded" for a payment that already succeeded would be a bug (and a 500). One event in Kafka
    @Test
    void theSameEventTwiceIsHandledOnce(CapturedOutput log) {
        Payment payment = aWaitingPayment();
        String eventId = "evt_" + UUID.randomUUID();
        String paid = event(eventId, "checkout.session.completed", payment, "paid");

        assertThat(deliverSigned(paid)).hasStatusOk();
        assertThat(deliverSigned(paid)).hasStatusOk();

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(log).contains("Stripe event " + eventId + " was already handled, ignored");
        assertThat(jdbc.sql("select count(*) from stripe_event where id = ?").param(eventId)
                .query(Long.class).single()).isEqualTo(1);
        assertThat(recordedFor(payment)).hasSize(1);
    }

    // Kafka does not answer (paused): it does not concern the webhook any more (step 10.2). The payment's status, the
    // Stripe event's id and our event in the outbox are committed, and Stripe gets its 200. The event waits in the
    // outbox until Kafka is back, and then the relay sends it. A try that failed while Kafka was paused may still
    // reach Kafka late (the producer keeps it): then our event is there twice, with the same eventId, at least once
    @Test
    void whenKafkaIsAwayTheEventWaitsInTheOutbox(CapturedOutput log) {
        Payment payment = aWaitingPayment();
        String eventId = "evt_" + UUID.randomUUID();
        String paid = event(eventId, "checkout.session.completed", payment, "paid");

        kafkaPaused(true);
        try {
            assertThat(deliverSigned(paid)).hasStatusOk();

            assertThat(statusOf(payment)).isEqualTo(PaymentStatus.SUCCEEDED);
            // The relay tries, fails, and tries AGAIN: it never gives the event up, and never marks it unconfirmed
            String notConfirmed = "(payments.succeeded for order " + payment.getOrderId() + ") not confirmed by Kafka";
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(log.getOut().lines()
                    .filter(line -> line.contains(notConfirmed)).count()).isGreaterThanOrEqualTo(2));
            assertThat(recordedFor(payment)).singleElement()
                    .satisfies(event -> assertThat(event.getPublishedAt()).isNull());
        } finally {
            kafkaPaused(false);
        }

        assertThat(publishedFor(payment, "payments.succeeded"))
                .allSatisfy(record -> assertThat(new JsonContent(record.value())).extractingPath("$.eventId")
                        .isEqualTo(PaymentEvents.eventIdFor(eventId).toString()));
    }

    // Completed, but the money is not there yet (a method that settles later): the payment keeps waiting
    @Test
    void aCompletedButUnpaidPageKeepsThePaymentWaiting() {
        Payment payment = aWaitingPayment();

        assertThat(deliverSigned(event("checkout.session.completed", payment, "unpaid"))).hasStatusOk();

        assertThat(statusOf(payment)).isEqualTo(PaymentStatus.PENDING);
        assertThat(recordedFor(payment)).isEmpty();
    }

    // A page payment never created (a Payment Link from the dashboard): acknowledged, so Stripe does not keep sending it
    @Test
    void aPageWeDoNotKnowIsAcknowledgedAndIgnored(CapturedOutput log) {
        assertThat(deliverSigned(PAGE_PAID.replace("evt_test_1", "evt_" + UUID.randomUUID())))
                .hasStatusOk();

        assertThat(log).contains("Stripe event for a page payment does not know (cs_test_a1, orderId 41), ignored");
    }

    // A payment page waiting for the customer, as POST /internal/checkout-sessions saves it
    private Payment aWaitingPayment() {
        String sessionId = "cs_test_" + UUID.randomUUID();
        return payments.save(new Payment(NEXT_ORDER_ID.getAndIncrement(), sessionId,
                "https://checkout.stripe.com/c/pay/" + sessionId, new BigDecimal("44.99"), "EUR"));
    }

    private PaymentStatus statusOf(Payment payment) {
        return payments.findById(payment.getId()).orElseThrow().getStatus();
    }

    // An event about this payment's page, with a new event id
    private static String event(String type, Payment payment, String paymentStatus) {
        return event("evt_" + UUID.randomUUID(), type, payment, paymentStatus);
    }

    private static String event(String eventId, String type, Payment payment, String paymentStatus) {
        return """
                {"id": "%s", "object": "event", "type": "%s", "created": 1731150000,
                 "data": {"object": {"id": "%s", "object": "checkout.session", "payment_status": "%s",
                                     "metadata": {"orderId": "%d"}}}}
                """.formatted(eventId, type, payment.getStripeSessionId(), paymentStatus, payment.getOrderId());
    }

    // payment's events for this payment's order in the outbox (recorded in the webhook's transaction, so there as
    // soon as the webhook has answered)
    private List<OutboxEvent> recordedFor(Payment payment) {
        return outbox.findByMessageKeyOrderById(payment.getOrderId().toString());
    }

    // The events published to this topic for this payment's order, once the relay has sent them (a moment after the
    // webhook's commit: Awaitility waits until there is at least one)
    private List<ConsumerRecord<String, String>> publishedFor(Payment payment, String topic) {
        return await().atMost(Duration.ofSeconds(30))
                .until(() -> inKafka(payment, topic), published -> !published.isEmpty());
    }

    // The topic read from its beginning up to its current end, by a consumer of its own
    private List<ConsumerRecord<String, String>> inKafka(Payment payment, String topic) {
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), null)) {
            List<TopicPartition> partitions = consumer.partitionsFor(topic).stream()
                    .map(partition -> new TopicPartition(topic, partition.partition()))
                    .toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            List<ConsumerRecord<String, String>> read = new ArrayList<>();
            while (partitions.stream().anyMatch(partition -> consumer.position(partition) < end.get(partition))) {
                consumer.poll(Duration.ofMillis(200)).forEach(read::add);
            }
            return read.stream().filter(record -> record.key().equals(payment.getOrderId().toString())).toList();
        }
    }

    // "docker pause": Kafka stops answering, but keeps its data
    private void kafkaPaused(boolean pause) {
        var docker = kafka.getDockerClient();
        if (pause) {
            docker.pauseContainerCmd(kafka.getContainerId()).exec();
        } else {
            docker.unpauseContainerCmd(kafka.getContainerId()).exec();
        }
    }

    private MvcTestResult deliverSigned(String payload) {
        return deliver(payload, sign(payload, WEBHOOK_SECRET, Instant.now()));
    }

    private MvcTestResult deliver(String payload, String signature) {
        return mvc.post().uri("/webhooks/stripe").contentType(MediaType.APPLICATION_JSON)
                .header("Stripe-Signature", signature).content(payload).exchange();
    }

    // What Stripe does before sending a webhook: HMAC-SHA256 with the webhook secret as the key (the whole string,
    // "whsec_" included), over "<timestamp>.<body>". The header carries the timestamp and the result in hex
    private static String sign(String payload, String secret, Instant timestamp) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signature = hmac.doFinal(
                    (timestamp.getEpochSecond() + "." + payload).getBytes(StandardCharsets.UTF_8));
            return "t=" + timestamp.getEpochSecond() + ",v1=" + HexFormat.of().formatHex(signature);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
