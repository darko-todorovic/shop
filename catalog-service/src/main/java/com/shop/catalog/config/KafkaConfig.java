package com.shop.catalog.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.kafka.support.converter.StringJacksonJsonMessageConverter;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.ExponentialBackOff;

// How catalog's @KafkaListener methods (reservation/OrderOutcomeListener) get their messages, and what happens when
// handling one fails. The same setup as cart's and order's KafkaConfig.
// catalog only reads from Kafka, so Spring Boot's own KafkaTemplate writes plain text (its default String
// serializer), and the dead letters can use it as cart does: no template of their own like order's
@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    // Named after the topic AND the group: orders.paid.catalog-service.DLT. notification (step 9.4) reads orders.paid
    // too, and its failures go to a dead letter topic of its own
    private static final String DEAD_LETTER_SUFFIX = ".catalog-service.DLT";

    @Bean
    RecordMessageConverter jsonConverter() {
        return new StringJacksonJsonMessageConverter();
    }

    @Bean
    NewTopic ordersPaidDeadLetterTopic() {
        return TopicBuilder.name("orders.paid" + DEAD_LETTER_SUFFIX).partitions(1).build();
    }

    @Bean
    NewTopic ordersCancelledDeadLetterTopic() {
        return TopicBuilder.name("orders.cancelled" + DEAD_LETTER_SUFFIX).partitions(1).build();
    }

    // Pauses of 1, 2, 4, 8 and 16 seconds for what is temporary, the dead letter topic at once for the rest
    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DeadLetterPublishingRecoverer deadLetters =
                new DeadLetterPublishingRecoverer(kafkaTemplate, KafkaConfig::deadLetterTopic);

        ExponentialBackOff pauses = new ExponentialBackOff(1000, 2);
        pauses.setMaxAttempts(5);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(deadLetters, pauses);
        errorHandler.defaultFalse();
        errorHandler.addRetryableExceptions(
                CannotCreateTransactionException.class,     // no connection to start the transaction with
                DataAccessResourceFailureException.class,   // the connection broke off in the middle
                // Spring's own "may work if tried again". It includes OptimisticLockingFailureException: releasing
                // stock changes a product (@Version, step 6.4b), and a checkout may reserve the same product at the
                // same moment. The next try reads the product again, with its new stock and version
                TransientDataAccessException.class);
        return errorHandler;
    }

    private static TopicPartition deadLetterTopic(ConsumerRecord<?, ?> record, Exception exception) {
        String deadLetterTopic = record.topic() + DEAD_LETTER_SUFFIX;
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        log.error("Message {}-{}@{} could not be handled, moved to {}: {}: {}", record.topic(), record.partition(),
                record.offset(), deadLetterTopic, cause.getClass().getSimpleName(), cause.getMessage());
        return new TopicPartition(deadLetterTopic, -1);
    }
}
