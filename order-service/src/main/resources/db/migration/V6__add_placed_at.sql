-- When the order was placed: the moment its draft became PENDING_PAYMENT (stock reserved, payment page ready). From
-- then on the order exists for the customer, and "my orders" shows it. A draft has none, and keeps none when the
-- clean-up cancels it (step 9.3): its customer was told "it did not work" (503), so it must not show up later as a
-- cancelled order they never placed. Orders from before this step were placed when they were created
ALTER TABLE orders ADD COLUMN placed_at TIMESTAMPTZ;
UPDATE orders SET placed_at = created_at WHERE status <> 'NEW';
