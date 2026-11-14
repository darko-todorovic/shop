package com.shop.order.saga;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

// Which events order has already handled (processed_event, V9; step 10.3)
@Component
class ProcessedEvents {

    // Plain SQL: one statement that inserts AND tells whether it inserted. JdbcClient takes part in the caller's JPA
    // transaction (the same database connection)
    private final JdbcClient jdbc;

    ProcessedEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // true: the first time, the caller goes on and changes the order. false: a repeat, the caller does nothing.
    // ON CONFLICT DO NOTHING: an id already there is no error, just 0 rows inserted. Two deliveries of the same event
    // at the same moment: the second INSERT waits until the first transaction ends, then finds the id (0 rows).
    // MANDATORY: only inside the caller's transaction, so the id is committed (or rolled back) with the change
    @Transactional(propagation = Propagation.MANDATORY)
    boolean firstTime(UUID eventId) {
        return jdbc.sql("INSERT INTO processed_event (event_id) VALUES (?) ON CONFLICT DO NOTHING")
                .param(eventId)
                .update() == 1;
    }
}
