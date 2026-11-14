package com.shop.payment.event;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxRepository extends JpaRepository<OutboxEvent, Long> {

    // ... where published_at is null order by id limit 100: the oldest events not sent yet, at most 100 per run of the
    // relay (the rest wait for the next run). Served by the partial index idx_outbox_event_unpublished (V3)
    List<OutboxEvent> findTop100ByPublishedAtIsNullOrderById();

    // All events of one order, oldest first (for the tests, and for a person looking for one order's events)
    List<OutboxEvent> findByMessageKeyOrderById(String messageKey);
}
