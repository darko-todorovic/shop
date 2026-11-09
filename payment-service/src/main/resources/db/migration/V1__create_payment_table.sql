-- One payment per order: the Stripe payment page (a Checkout Session) that order-service asked for, and how it ended
CREATE TABLE payment (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- order-service's order. It lives in order's database, which no other service may read, so there is no foreign
    -- key. UNIQUE: one payment per order. When order asks again for the same order (a retry), the existing payment
    -- is found instead of a second Stripe page being created
    order_id          BIGINT         NOT NULL UNIQUE,
    -- Stripe's id of the payment page (cs_test_...). Every webhook about the page carries it: this is how a webhook
    -- finds its payment (step 8.5)
    stripe_session_id VARCHAR(255)   NOT NULL UNIQUE,
    -- Stripe's page for the customer (https://checkout.stripe.com/c/pay/cs_test_...#...), given to order again if it
    -- asks twice. TEXT: Stripe's addresses can be several hundred characters long
    checkout_url      TEXT           NOT NULL,
    -- What the customer pays: the order's total, in euros like everywhere else in the shop. Converted to cents only
    -- when talking to Stripe (step 8.3)
    amount            NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    -- ISO currency code, e.g. EUR
    currency          VARCHAR(3)     NOT NULL,
    -- The enum's name as text (PaymentStatus in Java). The CHECK keeps out anything else, even from plain SQL.
    -- PENDING: the page waits for the customer; SUCCEEDED: paid; FAILED: the page expired unpaid (step 8.5)
    status            VARCHAR(20)    NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now()
);
