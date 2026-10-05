CREATE TABLE category (
    id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE
);

CREATE TABLE product (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name        VARCHAR(200)   NOT NULL,
    description TEXT,
    price       NUMERIC(10, 2) NOT NULL CHECK (price >= 0),
    stock       INTEGER        NOT NULL DEFAULT 0 CHECK (stock >= 0),
    category_id BIGINT         NOT NULL REFERENCES category (id),
    created_at  TIMESTAMPTZ    NOT NULL DEFAULT now()
);

-- PostgreSQL does not index foreign keys automatically; "products of a category" is a common query
CREATE INDEX idx_product_category_id ON product (category_id);
