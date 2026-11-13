package com.shop.order.config;

import com.shop.order.event.OrderEventNotPublishedException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.kafka.support.converter.StringJacksonJsonMessageConverter;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.ExponentialBackOff;

import java.util.Map;

// How order's @KafkaListener methods (saga/PaymentEventsListener) get their messages, and what happens when handling
// one fails. The same setup as cart's KafkaConfig (step 7.4), with one difference: the dead letters' own template.
// Spring Boot plugs the converter and the error handler below into every @KafkaListener by itself
@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    // Named after the topic AND the group, like cart's: payments.succeeded.order-service.DLT
    private static final String DEAD_LETTER_SUFFIX = ".order-service.DLT";

    // The JSON text -> the type of the listener method's parameter (PaymentSucceeded, PaymentFailed), after the poll,
    // where broken JSON becomes a ConversionException that the error handler can deal with
    @Bean
    RecordMessageConverter jsonConverter() {
        return new StringJacksonJsonMessageConverter();
    }

    // order creates the dead letter topics of what it reads (the topics themselves are payment's)
    @Bean
    NewTopic paymentsSucceededDeadLetterTopic() {
        return TopicBuilder.name("payments.succeeded" + DEAD_LETTER_SUFFIX).partitions(1).build();
    }

    @Bean
    NewTopic paymentsFailedDeadLetterTopic() {
        return TopicBuilder.name("payments.failed" + DEAD_LETTER_SUFFIX).partitions(1).build();
    }

    // A dead letter must be the original message, byte for byte, so it can be read and sent again later. But order's
    // own KafkaTemplate writes every value as JSON (for OrderPlaced), and the original is read as text: JSON would
    // wrap it in quotes, {"orderId":42} would become "{\"orderId\":42}". So dead letters get a template of their own:
    // the same settings (Kafka's address, acks, ...), only the value written as plain text.
    // defaultCandidate = false: it is injected only where it is asked for by name (below), never where someone just
    // asks for "a KafkaTemplate", and Spring Boot still creates its own KafkaTemplate next to it. As a bean, it is
    // closed with the application, and its producer with it.
    // Its own client id too: a copy of the settings would also copy the name, and Kafka would see two producers
    // called order-service-producer-1 (their metrics would collide)
    @Bean(defaultCandidate = false)
    KafkaTemplate<String, Object> deadLetterTemplate(ProducerFactory<String, Object> producerFactory) {
        return new KafkaTemplate<>(producerFactory, Map.of(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.CLIENT_ID_CONFIG, "order-service-dead-letters"));
    }

    // When a listener method throws (or its message cannot be converted), this decides what happens: a temporary
    // failure is retried after a pause; anything else can never work (broken JSON, an order that does not exist, an
    // event that does not fit the order's status) and goes to the dead letter topic at once. Either way the offset
    // is then committed, and the next message is handled
    @Bean
    DefaultErrorHandler errorHandler(@Qualifier("deadLetterTemplate") KafkaTemplate<String, Object> deadLetterTemplate) {
        DeadLetterPublishingRecoverer deadLetters =
                new DeadLetterPublishingRecoverer(deadLetterTemplate, KafkaConfig::deadLetterTopic);

        // Pauses of 1, 2, 4, 8 and 16 seconds: 6 tries in about half a minute, then the dead letter topic (as cart)
        ExponentialBackOff pauses = new ExponentialBackOff(1000, 2);
        pauses.setMaxAttempts(5);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(deadLetters, pauses);
        // Retry ONLY what is known to be temporary: the database or Kafka cannot be reached right now
        errorHandler.defaultFalse();
        errorHandler.addRetryableExceptions(
                CannotCreateTransactionException.class,     // no connection to start the transaction with
                DataAccessResourceFailureException.class,   // the connection broke off in the middle
                TransientDataAccessException.class,         // Spring's own "may work if tried again": timeouts, ...
                OrderEventNotPublishedException.class);     // Kafka did not confirm OrderPaid / OrderCancelled
        return errorHandler;
    }

    // Where a failed message goes: the dead letter topic of the topic it came from; partition -1 lets Kafka pick one.
    // Also where the failure is logged, so moving a message aside leaves a trace in order's log
    private static TopicPartition deadLetterTopic(ConsumerRecord<?, ?> record, Exception exception) {
        String deadLetterTopic = record.topic() + DEAD_LETTER_SUFFIX;
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        log.error("Message {}-{}@{} could not be handled, moved to {}: {}: {}", record.topic(), record.partition(),
                record.offset(), deadLetterTopic, cause.getClass().getSimpleName(), cause.getMessage());
        return new TopicPartition(deadLetterTopic, -1);
    }
}
