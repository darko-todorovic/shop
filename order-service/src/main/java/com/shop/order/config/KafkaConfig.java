package com.shop.order.config;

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

// How order's @KafkaListener methods (saga/PaymentEventsListener) get their messages, and what happens when handling
// one fails. The same setup as cart's and catalog's KafkaConfig. Since the outbox (step 10.1), order's producer writes
// plain text (the events are JSON already, in the outbox), so the dead letters use Spring Boot's own KafkaTemplate too.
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

    // When a listener method throws (or its message cannot be converted), this decides what happens: a temporary
    // failure is retried after a pause; anything else can never work (broken JSON, an order that does not exist, an
    // event that does not fit the order's status) and goes to the dead letter topic at once. Either way the offset
    // is then committed, and the next message is handled
    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DeadLetterPublishingRecoverer deadLetters =
                new DeadLetterPublishingRecoverer(kafkaTemplate, KafkaConfig::deadLetterTopic);

        // Pauses of 1, 2, 4, 8 and 16 seconds: 6 tries in about half a minute, then the dead letter topic (as cart)
        ExponentialBackOff pauses = new ExponentialBackOff(1000, 2);
        pauses.setMaxAttempts(5);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(deadLetters, pauses);
        // Retry ONLY what is known to be temporary: the database cannot be reached right now. (Kafka is no longer
        // one of them: the listener only writes order's events into the outbox, in its database transaction)
        errorHandler.defaultFalse();
        errorHandler.addRetryableExceptions(
                CannotCreateTransactionException.class,     // no connection to start the transaction with
                DataAccessResourceFailureException.class,   // the connection broke off in the middle
                TransientDataAccessException.class);        // Spring's own "may work if tried again": timeouts, ...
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
