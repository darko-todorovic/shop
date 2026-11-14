-- The customer's email address at checkout, from their Keycloak token (the "email" claim), so the order confirmation
-- can be sent to it (notification-service, step 9.4). A copy, like the product names: users live in Keycloak, and
-- an order keeps the address it was placed with. Empty for orders from before this step, and for a token without
-- an email. 320 characters: the longest address the email standard allows (64 before the @, 255 after it)
ALTER TABLE orders ADD COLUMN customer_email VARCHAR(320);
