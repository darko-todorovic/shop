-- The order's payment page (a Stripe Checkout Session, created by payment-service at checkout, step 8.4).
-- Empty for drafts, and for orders placed before this step
ALTER TABLE orders ADD COLUMN payment_session_id VARCHAR(255) UNIQUE; -- cs_test_...: one page per order, never shared
-- Where the customer pays. Kept so the page can be shown again: the same Idempotency-Key, or GET /orders/{id}
-- ("pay now" while the order waits for its payment). TEXT: Stripe's addresses can be several hundred characters long
ALTER TABLE orders ADD COLUMN checkout_url TEXT;
