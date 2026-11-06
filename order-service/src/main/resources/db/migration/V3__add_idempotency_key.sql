-- Every checkout attempt carries its own key from the client (the Idempotency-Key header). The same key again must
-- never place a second order, so the key is unique per customer: one customer cannot use a key twice, and two
-- customers who happen to pick the same UUID do not get in each other's way
ALTER TABLE orders ADD COLUMN idempotency_key UUID;

-- Orders placed before this step came without a key: they get a random one, so the column can be NOT NULL
UPDATE orders SET idempotency_key = gen_random_uuid();
ALTER TABLE orders ALTER COLUMN idempotency_key SET NOT NULL;

-- The unique constraint is the real guard: even two requests at the very same moment cannot both insert an order
-- with the same key (step 7.6b). Its index also serves the lookup "this customer's order with this key"
ALTER TABLE orders ADD CONSTRAINT orders_customer_id_idempotency_key_key UNIQUE (customer_id, idempotency_key);
