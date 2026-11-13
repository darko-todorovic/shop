package com.shop.notification;

import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.converter.ConversionException;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// notification as it runs in production: order's JSON goes through the test Kafka, the listener and Spring's
// JavaMailSender into a real Mailpit, and the test reads the email back from Mailpit's JSON API. Every test writes to
// an address of its own, so the tests never see each other's emails
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class OrderPaidEmailIntegrationTest {

    // Spring Boot's KafkaTemplate sends plain text: exactly the bytes order-service sends
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    @Qualifier("mailpit")
    GenericContainer<?> mailpit;

    private RestClient mailpitApi;

    private final String address = "alice-" + UUID.randomUUID() + "@example.com";

    @BeforeEach
    void mailpitApi() {
        mailpitApi = RestClient.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025));
    }

    @Test
    void aPaidOrderSendsTheCustomerAConfirmation() {
        send(4201, orderPaidJson(4201, "\"" + address + "\""));

        await().untilAsserted(() -> assertThat(mailsTo(address)).hasSize(1));
        String mail = mailpitApi.get().uri("/api/v1/message/{id}", mailsTo(address).getFirst())
                .retrieve().body(String.class);
        assertThat(JsonPath.<String>read(mail, "$.From.Address")).isEqualTo("shop@example.com");
        assertThat(JsonPath.<String>read(mail, "$.Subject")).isEqualTo("Your order 4201 is paid");
        assertThat(JsonPath.<String>read(mail, "$.Text"))
                .contains("thank you for your order 4201")
                .contains("3 x Spring in Action, 44.99 each")
                .contains("1 x Kafka: The Definitive Guide, 42.50 each")
                .contains("Total: 177.47");
    }

    // An order placed before step 9.4 has no address: nothing to send, and nothing to retry or move aside
    @Test
    void anOrderWithoutAnEmailAddressSendsNothing(CapturedOutput log) {
        send(4202, orderPaidJson(4202, "null"));

        await().untilAsserted(() -> assertThat(log.getOut())
                .contains("Order 4202 was paid, but has no email address: no confirmation sent"));
    }

    // Broken JSON goes to notification's own dead letter topic, and the valid event behind it is still handled
    @Test
    void brokenJsonGoesToTheDeadLetterTopic() {
        String brokenKey = "broken-" + UUID.randomUUID();

        send(brokenKey, "{this is not json");
        send(4203, orderPaidJson(4203, "\"" + address + "\""));

        await().untilAsserted(() -> assertThat(mailsTo(address)).hasSize(1));
        ConsumerRecord<String, String> broken = readDeadLetter(brokenKey);
        assertThat(broken.value()).isEqualTo("{this is not json");
        assertThat(header(broken, "kafka_dlt-original-consumer-group")).isEqualTo("notification-service");
        assertThat(header(broken, "kafka_dlt-exception-cause-fqcn")).isEqualTo(ConversionException.class.getName());
    }

    // "docker pause": Mailpit stops answering. Each try waits for its greeting until the read timeout (5 s), then the
    // error handler pauses and tries again. Mailpit comes back after the second try, and the email arrives, once
    @Test
    void whenTheMailServerIsAwayTheEmailIsRetried(CapturedOutput log) {
        pauseMailpit(true);
        try {
            send(4204, orderPaidJson(4204, "\"" + address + "\""));
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(log.getOut().lines()
                    .filter(line -> line.contains("Sending the confirmation for order 4204 ")).count())
                    .isGreaterThanOrEqualTo(2));
        } finally {
            pauseMailpit(false);
        }

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(mailsTo(address)).hasSize(1));
    }

    private void send(Object key, String json) {
        kafkaTemplate.send("orders.paid", key.toString(), json).join(); // join: wait until Kafka has stored it
    }

    // The JSON order-service sends (its OrderPaid record), with the fields notification does not read too.
    // The address is JSON: a quoted string, or null
    private static String orderPaidJson(long orderId, String customerEmailJson) {
        return """
                {"eventId": "%s", "occurredAt": "2026-11-13T14:05:09Z", "orderId": %d, "customerId": "alice-id",
                 "customerEmail": %s,
                 "items": [{"productId": 5, "productName": "Spring in Action", "unitPrice": 44.99, "quantity": 3},
                           {"productId": 6, "productName": "Kafka: The Definitive Guide", "unitPrice": 42.50,
                            "quantity": 1}],
                 "total": 177.47}""".formatted(UUID.randomUUID(), orderId, customerEmailJson);
    }

    // The ids of the emails Mailpit received for this address (its list of messages, newest first)
    private List<String> mailsTo(String to) {
        String messages = mailpitApi.get().uri("/api/v1/messages?limit=500").retrieve().body(String.class);
        return JsonPath.read(messages, "$.messages[?(@.To[0].Address == '" + to + "')].ID");
    }

    private ConsumerRecord<String, String> readDeadLetter(String key) {
        Properties fromTheStart = new Properties();
        fromTheStart.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer =
                     consumerFactory.createConsumer("test-" + UUID.randomUUID(), null, null, fromTheStart)) {
            consumer.subscribe(List.of("orders.paid.notification-service.DLT"));
            AtomicReference<ConsumerRecord<String, String>> found = new AtomicReference<>();
            await().untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(record -> {
                    if (record.key().equals(key)) {
                        found.set(record);
                    }
                });
                assertThat(found.get()).isNotNull();
            });
            return found.get();
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private void pauseMailpit(boolean pause) {
        var docker = mailpit.getDockerClient();
        if (pause) {
            docker.pauseContainerCmd(mailpit.getContainerId()).exec();
        } else {
            docker.unpauseContainerCmd(mailpit.getContainerId()).exec();
        }
    }
}
