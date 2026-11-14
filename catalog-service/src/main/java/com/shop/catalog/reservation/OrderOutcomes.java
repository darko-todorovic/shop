package com.shop.catalog.reservation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// What an order's outcome does to its reservations, at most once per event (step 10.3). ONE transaction per event:
// remember the event's id (processed_event), then confirm or release the stock. StockReservationService's own
// @Transactional joins this transaction, so the id and the change are committed together, or neither. A repeat (the
// same eventId: Kafka's at-least-once delivery, or order's outbox sending twice) changes nothing.
// StockReservationService still treats an order whose reservations already have the outcome as a repeat: that catches
// a DIFFERENT event with the same outcome (an order cancelled twice: by its expired page and by the clean-up)
@Service
class OrderOutcomes {

    private static final Logger log = LoggerFactory.getLogger(OrderOutcomes.class);

    private final ProcessedEvents processedEvents;
    private final StockReservationService reservations;

    OrderOutcomes(ProcessedEvents processedEvents, StockReservationService reservations) {
        this.processedEvents = processedEvents;
        this.reservations = reservations;
    }

    @Transactional
    public void paid(OrderPaid event) {
        if (!processedEvents.firstTime(event.eventId())) {
            log.info("OrderPaid {} for order {} was already handled: delivered again, nothing to do",
                    event.eventId(), event.orderId());
            return;
        }
        reservations.confirm(event.orderId());
    }

    @Transactional
    public void cancelled(OrderCancelled event) {
        if (!processedEvents.firstTime(event.eventId())) {
            log.info("OrderCancelled {} for order {} was already handled: delivered again, nothing to do",
                    event.eventId(), event.orderId());
            return;
        }
        reservations.release(event.orderId());
    }
}
