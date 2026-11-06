package com.shop.cart.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.converter.RecordMessageConverter;
import org.springframework.kafka.support.converter.StringJacksonJsonMessageConverter;
import org.springframework.util.backoff.ExponentialBackOff;

// How cart's @KafkaListener methods get their messages, and what happens when handling one fails.
// Spring Boot plugs both the converter and the error handler below into every @KafkaListener by itself
@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    // Messages that can never be handled end up here: an ordinary topic, the original message unchanged, plus
    // headers saying where it came from and why it failed (kafka_dlt-exception-message, ...). Named after the topic
    // AND the group: when another service reads orders.placed too, its failures do not mix with cart's
    private static final String DEAD_LETTER_SUFFIX = ".cart-service.DLT";

    // The JSON text -> the type of the listener method's parameter (OrderPlaced). It runs after the poll, inside
    // Spring, so broken JSON becomes a ConversionException that the error handler below can deal with
    @Bean
    RecordMessageConverter jsonConverter() {
        return new StringJacksonJsonMessageConverter();
    }

    // cart creates its own dead letter topic, like order creates the topics it publishes to (automatic creation is
    // off in our Kafka). One partition is plenty: it only holds failures, and their order does not matter
    @Bean
    NewTopic ordersPlacedDeadLetterTopic() {
        return TopicBuilder.name("orders.placed" + DEAD_LETTER_SUFFIX).partitions(1).build();
    }

    // When a listener method throws (or its message cannot be converted), this decides what happens.
    // Temporary failures are retried after a pause: the same message may well work a few seconds later. Everything
    // else can never work, however often it is tried (broken JSON, no value at all, a bug): the recoverer runs AT
    // ONCE and sends the message to the dead letter topic. Either way the offset is then committed, and the next
    // message is handled
    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        // The record is sent as it was read: its text value, with Spring Boot's default String serializer
        DeadLetterPublishingRecoverer deadLetters =
                new DeadLetterPublishingRecoverer(kafkaTemplate, KafkaConfig::deadLetterTopic);

        // Pauses of 1, 2, 4, 8 and 16 seconds between the tries: 6 tries in about half a minute, then the dead letter
        // topic. Meanwhile this consumer handles NOTHING else (it waits on its own thread): the messages behind the
        // failing one in its partition must not overtake it, and with one cart instance all three partitions wait.
        // The whole series must stay well below max.poll.interval.ms (5 minutes), or Kafka thinks the consumer died
        ExponentialBackOff pauses = new ExponentialBackOff(1000, 2);
        pauses.setMaxAttempts(5);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(deadLetters, pauses);
        // Retry ONLY what is known to be temporary: Redis unreachable, or not answering in time (the same two
        // exceptions that make cart's API answer 503). Anything else goes to the dead letter topic without a retry
        errorHandler.defaultFalse();
        errorHandler.addRetryableExceptions(RedisConnectionFailureException.class, QueryTimeoutException.class);
        return errorHandler;
    }

    // Where a failed message goes: the dead letter topic of the topic it came from. Partition -1 lets Kafka pick one
    // (from the key). Spring calls this once per failed message, so it is also where the failure is logged:
    // otherwise moving a message aside would leave no trace in cart's log, only in the dead letter topic
    private static TopicPartition deadLetterTopic(ConsumerRecord<?, ?> record, Exception exception) {
        String deadLetterTopic = record.topic() + DEAD_LETTER_SUFFIX;
        // Spring wraps the real problem ("Listener failed"); the innermost cause says what it was
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        log.error("Message {}-{}@{} could not be handled, moved to {}: {}: {}", record.topic(), record.partition(),
                record.offset(), deadLetterTopic, cause.getClass().getSimpleName(), cause.getMessage());
        return new TopicPartition(deadLetterTopic, -1);
    }
}
