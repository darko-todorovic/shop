package com.shop.notification.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.kafka.support.converter.StringJacksonJsonMessageConverter;
import org.springframework.mail.MailSendException;
import org.springframework.util.backoff.ExponentialBackOff;

// How notification's @KafkaListener (OrderPaidListener) gets its messages, and what happens when handling one fails.
// The same setup as catalog's: notification only reads from Kafka, so Spring Boot's own KafkaTemplate writes plain
// text, and the dead letters use it
@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    // orders.paid.notification-service.DLT: catalog's failures with the same topic go to a dead letter topic of
    // their own (orders.paid.catalog-service.DLT)
    private static final String DEAD_LETTER_SUFFIX = ".notification-service.DLT";

    @Bean
    RecordMessageConverter jsonConverter() {
        return new StringJacksonJsonMessageConverter();
    }

    @Bean
    NewTopic ordersPaidDeadLetterTopic() {
        return TopicBuilder.name("orders.paid" + DEAD_LETTER_SUFFIX).partitions(1).build();
    }

    // Pauses of 1, 2, 4, 8 and 16 seconds while the mail server cannot be reached, the dead letter topic at once
    // for everything else
    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DeadLetterPublishingRecoverer deadLetters =
                new DeadLetterPublishingRecoverer(kafkaTemplate, KafkaConfig::deadLetterTopic);

        ExponentialBackOff pauses = new ExponentialBackOff(1000, 2);
        pauses.setMaxAttempts(5);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(deadLetters, pauses);
        errorHandler.defaultFalse();
        // The mail server did not answer, or refused for now. Not a wrong password (MailAuthenticationException) or
        // a broken address (MailParseException): those never get better by trying again
        errorHandler.addRetryableExceptions(MailSendException.class);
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
