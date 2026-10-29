-- A status for drafts (checkout, step 6.6): NEW = saved, but its stock is not reserved in catalog yet.
-- A customer never sees a NEW order; it becomes PENDING_PAYMENT once catalog has reserved the stock.
-- Postgres named the column's CHECK "orders_status_check" (table_column_check). A CHECK cannot be changed, only
-- replaced: drop it and add one that also allows NEW. Both happen in this migration's transaction
ALTER TABLE orders DROP CONSTRAINT orders_status_check;
ALTER TABLE orders ADD CONSTRAINT orders_status_check
    CHECK (status IN ('NEW', 'PENDING_PAYMENT', 'PAID', 'CANCELLED'));
