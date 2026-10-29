-- Optimistic locking (@Version in Product). Every UPDATE of a product checks that the row is still the version it
-- was read as, and raises the version by one:
--   update product set stock = 0, version = 8 where id = 25 and version = 7
-- If another transaction changed the row in the meantime, the version is 8 already, no row matches, and Hibernate
-- refuses to commit instead of silently overwriting the other change. Existing products start at version 0
ALTER TABLE product ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
