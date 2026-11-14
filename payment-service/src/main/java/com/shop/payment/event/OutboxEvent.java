package com.shop.payment.event;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

// One event waiting in the outbox (V3), or already sent: where it goes in Kafka, and what it says. A copy of
// order-service's (services share no code)
@Entity
@Table(name = "outbox_event")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String topic;

    private String messageKey;

    private String payload;

    private Instant createdAt;

    private Instant publishedAt;

    protected OutboxEvent() {
    }

    OutboxEvent(String topic, String messageKey, String payload) {
        this.topic = topic;
        this.messageKey = messageKey;
        this.payload = payload;
        // Postgres stores microseconds; without truncating, the value in memory would differ from the stored one
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    // Kafka has confirmed it: the relay will not send it again
    void markPublished() {
        this.publishedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public String getTopic() {
        return topic;
    }

    public String getMessageKey() {
        return messageKey;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
