-- Optimistic locking for orders (step 9.3), like catalog's products (step 6.4b). From now on two writers can change
-- the same order at the same moment: the clean-up job cancels an old draft while payment's PaymentFailed for it
-- arrives, or a second order-service instance runs the same clean-up. Hibernate adds "and version = <the version it
-- read>" to every UPDATE and raises the version by one, so the second writer's UPDATE finds no row and fails
-- instead of silently overwriting the first one's change. Existing orders start at 0
ALTER TABLE orders ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- The clean-up job looks for drafts older than a few minutes, every minute. A partial index: only the rows with
-- status NEW are in it (a handful at any time), not every order ever placed, so it stays tiny and the search is fast
CREATE INDEX idx_orders_new_created_at ON orders (created_at) WHERE status = 'NEW';
