-- Stock held for an order between checkout and payment (see "Stock reservation status" in docs/PLAN.md):
--   RESERVED ──OrderPaid──► CONFIRMED (the stock stays taken), RESERVED ──OrderCancelled──► RELEASED (it goes back).
-- product.stock is the stock still AVAILABLE: a reservation subtracts from it at once, so two customers can never
-- be promised the same last item. One row per product of an order
CREATE TABLE stock_reservation (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- order-service's order id. Orders live in order's database, which no other service may read: no foreign key
    order_id   BIGINT      NOT NULL,
    -- Our own product: a foreign key. A product with reservations cannot be deleted
    product_id BIGINT      NOT NULL REFERENCES product (id),
    quantity   INTEGER     NOT NULL CHECK (quantity > 0),
    status     VARCHAR(20) NOT NULL CHECK (status IN ('RESERVED', 'CONFIRMED', 'RELEASED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- One row per product in an order. Its index starts with order_id, so it also finds all rows of an order
    UNIQUE (order_id, product_id)
);

-- Deleting a product makes Postgres look for reservations that point to it (the foreign key check).
-- Without this index it would read the whole table every time
CREATE INDEX idx_stock_reservation_product_id ON stock_reservation (product_id);
