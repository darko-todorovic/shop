-- Idempotent consumer (step 10.3), like order-service's processed_event. Every event catalog handles (order's
-- OrderPaid, OrderCancelled) leaves its id here, in the SAME transaction as the change it makes to the reservations:
-- the first delivery inserts the id and confirms or releases the stock; a repeat finds the id and changes nothing.
-- If the change fails, its id is rolled back with it, and the next delivery handles the event after all.
-- The rows only grow; a production system deletes those older than Kafka's retention (7 days)
CREATE TABLE processed_event (
    -- The event's own id (eventId in its JSON)
    event_id     UUID        PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
