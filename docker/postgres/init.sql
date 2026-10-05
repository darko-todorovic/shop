-- Runs only once: the first time the container starts with an empty data volume.
-- One database and one user per service, so each service can reach only its own data.
-- The passwords are for local development only.

CREATE USER catalog_user WITH PASSWORD 'catalog_pass';
CREATE DATABASE catalog OWNER catalog_user;
REVOKE ALL ON DATABASE catalog FROM PUBLIC;

CREATE USER order_user WITH PASSWORD 'order_pass';
CREATE DATABASE orders OWNER order_user;
REVOKE ALL ON DATABASE orders FROM PUBLIC;

CREATE USER payment_user WITH PASSWORD 'payment_pass';
CREATE DATABASE payments OWNER payment_user;
REVOKE ALL ON DATABASE payments FROM PUBLIC;
