-- Demo orders for local development. Flyway runs this folder (db/dev) only with the "dev" profile.
-- Version 1.1: it runs right after V1 (the tables), and any later schema migration changes it like real data.
--
-- Three orders belong to alice: 33452555-... is her id in Keycloak (fixed in docker/keycloak/shop-realm.json), the
-- "sub" claim of her token. One belongs to another customer, so alice can try to open it (-> 404).
-- The product ids, names and prices are catalog's demo products (catalog-service/src/main/resources/db/dev).
-- Each INSERT INTO orders hands its generated id to the INSERT INTO order_item below it (WITH ... RETURNING id).
-- The totals are written by hand: they must equal the sum of unit_price x quantity of the order's items.

-- Order 1: alice, paid two months ago. Clean Code cost 34.90 then; catalog sells it for 39.90 now.
-- The order keeps the old price: that is why order_item copies it. 34.90 + 2 x 24.99 = 84.88
WITH new_order AS (
    INSERT INTO orders (customer_id, status, total, created_at)
    VALUES ('33452555-af65-42df-8497-c51ef0f931d1', 'PAID', 84.88, now() - INTERVAL '60 days')
    RETURNING id
)
INSERT INTO order_item (order_id, product_id, product_name, unit_price, quantity)
SELECT new_order.id, item.product_id, item.product_name, item.unit_price, item.quantity
FROM new_order, (VALUES
    (1, 'Clean Code', 34.90, 1),
    (13, 'Wireless Mouse', 24.99, 2)
) AS item (product_id, product_name, unit_price, quantity);

-- Order 2: ANOTHER customer (no Keycloak user, just a made-up id). 59.00
WITH new_order AS (
    INSERT INTO orders (customer_id, status, total, created_at)
    VALUES ('demo-other-customer', 'PAID', 59.00, now() - INTERVAL '45 days')
    RETURNING id
)
INSERT INTO order_item (order_id, product_id, product_name, unit_price, quantity)
SELECT new_order.id, item.product_id, item.product_name, item.unit_price, item.quantity
FROM new_order, (VALUES
    (25, 'Chess Set', 59.00, 1)
) AS item (product_id, product_name, unit_price, quantity);

-- Order 3: alice, cancelled (the payment failed). 89.50
WITH new_order AS (
    INSERT INTO orders (customer_id, status, total, created_at)
    VALUES ('33452555-af65-42df-8497-c51ef0f931d1', 'CANCELLED', 89.50, now() - INTERVAL '20 days')
    RETURNING id
)
INSERT INTO order_item (order_id, product_id, product_name, unit_price, quantity)
SELECT new_order.id, item.product_id, item.product_name, item.unit_price, item.quantity
FROM new_order, (VALUES
    (14, 'Mechanical Keyboard', 89.50, 1)
) AS item (product_id, product_name, unit_price, quantity);

-- Order 4: alice, placed two hours ago and not paid yet. 45.00 + 2 x 39.99 = 124.98
WITH new_order AS (
    INSERT INTO orders (customer_id, status, total, created_at)
    VALUES ('33452555-af65-42df-8497-c51ef0f931d1', 'PENDING_PAYMENT', 124.98, now() - INTERVAL '2 hours')
    RETURNING id
)
INSERT INTO order_item (order_id, product_id, product_name, unit_price, quantity)
SELECT new_order.id, item.product_id, item.product_name, item.unit_price, item.quantity
FROM new_order, (VALUES
    (2, 'Effective Java', 45.00, 1),
    (21, 'USB-C Hub', 39.99, 2)
) AS item (product_id, product_name, unit_price, quantity);
