-- Idempotent consumer (step 10.3). Kafka delivers at least once, and since the outbox (steps 10.1, 10.2) a producer
-- may also send the same event twice. So every event order handles (payment's PaymentSucceeded, PaymentFailed) leaves
-- its id here, in the SAME transaction as the change it makes: the first delivery inserts the id and changes the
-- order; a repeat finds the id and changes nothing. If the change fails, its id is rolled back with it, and the next
-- delivery handles the event after all. At least once + idempotent = effectively once.
-- The rows only grow; a production system deletes those older than Kafka's retention (7 days): an event older than
-- that can no longer be delivered again
CREATE TABLE processed_event (
    -- The event's own id (eventId in its JSON), unique across all topics: random or derived UUIDs
    event_id     UUID        PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
