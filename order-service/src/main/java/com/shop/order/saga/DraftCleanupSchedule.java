package com.shop.order.saga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

// When the draft clean-up runs: every order.draft-cleanup.interval (1 minute). A class of its own so the tests can
// switch the timer off (order.draft-cleanup.scheduled=false) and still use DraftCleanup: in the middle of other tests,
// a clean-up running by itself every minute would cancel their drafts
@Component
@ConditionalOnBooleanProperty(name = "order.draft-cleanup.scheduled", matchIfMissing = true)
class DraftCleanupSchedule {

    private static final Logger log = LoggerFactory.getLogger(DraftCleanupSchedule.class);

    // One constant for both annotations below: @Scheduled and @Value must name the same setting
    private static final String INTERVAL = "${order.draft-cleanup.interval}";

    private final DraftCleanup cleanup;

    // The interval is read here too, although only @Scheduled uses it: so the log shows how often the job runs
    DraftCleanupSchedule(DraftCleanup cleanup, @Value(INTERVAL) Duration interval) {
        this.cleanup = cleanup;
        log.info("Abandoned drafts are looked for every {}", interval);
    }

    // fixedDelay: the next run starts one interval after the previous one ENDED, so runs never overlap within one
    // instance. initialDelay: the first run one interval after startup, not while the application is still starting
    @Scheduled(fixedDelayString = INTERVAL, initialDelayString = INTERVAL)
    void run() {
        cleanup.cancelAbandonedDrafts();
    }
}
