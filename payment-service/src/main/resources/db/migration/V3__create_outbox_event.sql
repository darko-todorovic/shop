-- The transactional outbox (step 10.2, the same as order-service's V8). payment no longer sends its events to Kafka
-- inside the Stripe webhook: it writes each one into this table, in the SAME transaction as the payment's new status
-- and the Stripe event's id (stripe_event). All three are committed together, or none is. A separate relay
-- (event/OutboxRelay) reads the rows not published yet, sends them to Kafka, and marks them
CREATE TABLE outbox_event (
    -- Also the order of publishing: the relay sends the rows by id
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic        VARCHAR(255) NOT NULL,
    -- The Kafka key: the order's id, which picks the partition, as before
    message_key  VARCHAR(255) NOT NULL,
    -- The event as JSON, written once, here: Kafka receives exactly these bytes
    payload      TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- When Kafka confirmed it. Empty: still to be sent
    published_at TIMESTAMPTZ
);

-- The relay asks "the oldest rows not published yet" twice a second. A partial index: only those rows are in it
CREATE INDEX idx_outbox_event_unpublished ON outbox_event (id) WHERE published_at IS NULL;
