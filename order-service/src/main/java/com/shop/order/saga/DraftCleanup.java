package com.shop.order.saga;

import com.shop.order.Order;
import com.shop.order.OrderRepository;
import com.shop.order.OrderStatus;
import com.shop.order.event.OrderCancelled;
import com.shop.order.event.OrderEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

// Cancels drafts nobody will finish. A checkout that ended with a 503 (catalog or payment gave no clear answer)
// leaves its draft (NEW) on purpose: catalog may have reserved its stock all the same, and only the answer got lost.
// This is the clean-up CheckoutService's comments promise: drafts older than max-age (5 minutes) are cancelled, and
// OrderCancelled ("abandoned") makes catalog release whatever it reserved for them, or nothing (step 9.2). That makes
// the customer's 503 true: this checkout did not happen. RECONCILIATION: when a call's outcome is unknown, a later
// check settles it, and here the settlement is a compensation, not a retry, because the customer was already told
// "it did not work" and may have checked out again since.
//
// Every draft in a transaction of its own, like a payment event: cancel, publish and wait for Kafka, then commit.
// If Kafka does not confirm, or another writer changed the draft meanwhile (@Version: PaymentFailed cancelled it, or
// a second order instance runs the same job), that draft is rolled back and skipped, and the next run looks again.
// Two instances can both publish OrderCancelled for one draft before one of their commits fails: the event has the
// same id both times, and catalog treats a second release as a repeat
@Component
class DraftCleanup {

    private static final Logger log = LoggerFactory.getLogger(DraftCleanup.class);

    // One constant for both annotations below: @Scheduled and @Value must name the same setting
    private static final String INTERVAL = "${order.draft-cleanup.interval}";

    private final OrderRepository orderRepository;
    private final OrderEvents orderEvents;
    private final TransactionTemplate transaction;
    private final Duration maxAge;

    // The interval is read here too, although only @Scheduled uses it: so a missing setting stops the application
    // (and every test) at startup, and the log shows what the job does
    DraftCleanup(OrderRepository orderRepository, OrderEvents orderEvents, PlatformTransactionManager transactionManager,
                 @Value("${order.draft-cleanup.max-age}") Duration maxAge, @Value(INTERVAL) Duration interval) {
        this.orderRepository = orderRepository;
        this.orderEvents = orderEvents;
        // A transaction started in code instead of by @Transactional: one per draft, inside the loop. (A
        // @Transactional method of this same class would not work: a call from inside the class skips Spring's proxy)
        this.transaction = new TransactionTemplate(transactionManager);
        this.maxAge = maxAge;
        log.info("Drafts older than {} are cancelled, checked every {}", maxAge, interval);
    }

    // fixedDelay: the next run starts one interval after the previous one ENDED, so runs never overlap within one
    // instance. initialDelay: the first run one interval after startup, not while the application is still starting
    @Scheduled(fixedDelayString = INTERVAL, initialDelayString = INTERVAL)
    public void cancelAbandonedDrafts() {
        Instant cutoff = Instant.now().minus(maxAge);
        for (Order draft : orderRepository.findTop100ByStatusAndCreatedAtBeforeOrderByCreatedAt(OrderStatus.NEW, cutoff)) {
            try {
                transaction.executeWithoutResult(status -> cancel(draft.getId()));
            } catch (RuntimeException e) {
                // Rolled back; the draft is still NEW (or someone else settled it), and the next run sees it again
                log.warn("Draft order {} was not cleaned up, the next run tries again: {}", draft.getId(), e.toString());
            }
        }
    }

    // Loaded again inside the transaction: since the search, its checkout may have finished, or PaymentFailed may
    // have cancelled it
    private void cancel(long orderId) {
        Order order = orderRepository.findById(orderId).orElseThrow();
        if (order.getStatus() != OrderStatus.NEW) {
            return;
        }
        order.cancel();
        orderEvents.publishAndWait(new OrderCancelled(eventIdFor(orderId), Instant.now(), orderId, "abandoned"));
        log.info("Draft order {} from {} was never finished: cancelled", orderId, order.getCreatedAt());
    }

    // A draft is abandoned only once, so its id alone names the event: the same id on every try
    static UUID eventIdFor(long orderId) {
        return UUID.nameUUIDFromBytes(("order-abandoned:" + orderId).getBytes(StandardCharsets.UTF_8));
    }
}
