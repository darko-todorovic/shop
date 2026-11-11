-- Every Stripe event payment has handled, by Stripe's id (evt_...). Stripe delivers each event AT LEAST once: when our
-- answer is late or lost, it sends the same event again, with the same id. A row here means "already handled": the
-- repeat is acknowledged (200) and nothing else happens. Written in the same transaction as the change the event
-- caused, so "changed" and "remembered as handled" happen together or not at all
CREATE TABLE stripe_event (
    id          VARCHAR(255) PRIMARY KEY,
    -- checkout.session.completed, ... (for looking at the table; the code does not read it)
    type        VARCHAR(100) NOT NULL,
    received_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
