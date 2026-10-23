-- "order" is a reserved word in SQL (ORDER BY), so the table is called "orders"
CREATE TABLE orders (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- The customer's Keycloak user id (the "sub" claim of the JWT). Users live in Keycloak, not in this database,
    -- so there is no foreign key. Keycloak's ids are UUIDs; OpenID Connect allows up to 255 characters
    customer_id VARCHAR(255)   NOT NULL,
    -- The enum's name as text (OrderStatus in Java). The CHECK keeps out anything else, even from plain SQL
    status      VARCHAR(20)    NOT NULL CHECK (status IN ('PENDING_PAYMENT', 'PAID', 'CANCELLED')),
    -- Stored, not summed up on every read: it is what the customer pays and what "my orders" shows.
    -- Larger than a product price (NUMERIC(10, 2)): many items of an expensive product add up
    total       NUMERIC(12, 2) NOT NULL CHECK (total >= 0),
    created_at  TIMESTAMPTZ    NOT NULL DEFAULT now()
);

-- "My orders" (step 6.2) looks orders up by customer
CREATE INDEX idx_orders_customer_id ON orders (customer_id);

CREATE TABLE order_item (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id     BIGINT         NOT NULL REFERENCES orders (id),
    -- catalog-service's product id. The product lives in catalog's database, which no other service may read,
    -- so there is no foreign key
    product_id   BIGINT         NOT NULL,
    -- COPIES of the product's name and price at the moment of purchase. The order must show what the customer
    -- bought and paid, even after catalog renames the product, changes its price or deletes it
    product_name VARCHAR(200)   NOT NULL,
    unit_price   NUMERIC(10, 2) NOT NULL CHECK (unit_price >= 0),
    quantity     INTEGER        NOT NULL CHECK (quantity > 0),
    -- One line per product in an order. Its index starts with order_id, so it also serves
    -- "the items of order X" (no separate index on order_id needed)
    UNIQUE (order_id, product_id)
);
