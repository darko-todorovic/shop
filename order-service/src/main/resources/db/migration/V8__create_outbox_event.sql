-- The transactional outbox (step 10.1). order-service no longer sends its events to Kafka where they happen: it
-- writes each one into this table, in the SAME transaction as the change it reports (the order placed, paid,
-- cancelled). Both are committed together, or neither is: no order without its event, no event without its order.
-- A separate relay (event/OutboxRelay) reads the rows not published yet, sends them to Kafka, and marks them
CREATE TABLE outbox_event (
    -- Also the order of publishing: the relay sends the rows by id, so the events of one order leave in the order
    -- they happened
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic        VARCHAR(255) NOT NULL,
    -- The Kafka key: the order's id, which picks the partition, as before
    message_key  VARCHAR(255) NOT NULL,
    -- The event as JSON, written once, here: Kafka receives exactly these bytes
    payload      TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- When Kafka confirmed it. Empty: still to be sent. Published rows stay, so you can look at them; a production
    -- system would delete the old ones regularly
    published_at TIMESTAMPTZ
);

-- The relay asks "the oldest rows not published yet" twice a second. A partial index: only those rows are in it
CREATE INDEX idx_outbox_event_unpublished ON outbox_event (id) WHERE published_at IS NULL;
