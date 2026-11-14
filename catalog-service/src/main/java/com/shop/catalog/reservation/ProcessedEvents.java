package com.shop.catalog.reservation;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

// Which events catalog has already handled (processed_event, V4; step 10.3). A copy of order-service's
@Component
class ProcessedEvents {

    private final JdbcClient jdbc;

    ProcessedEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // true: the first time, the caller goes on. false: a repeat, the caller does nothing. ON CONFLICT DO NOTHING: an
    // id already there is no error, just 0 rows inserted (a second delivery at the same moment waits for the first's
    // transaction, then finds the id). MANDATORY: committed or rolled back together with the caller's change
    @Transactional(propagation = Propagation.MANDATORY)
    boolean firstTime(UUID eventId) {
        return jdbc.sql("INSERT INTO processed_event (event_id) VALUES (?) ON CONFLICT DO NOTHING")
                .param(eventId)
                .update() == 1;
    }
}
