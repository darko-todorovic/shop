# Shop

An e-commerce learning project built from Spring Boot microservices, with Kafka, Keycloak, Redis and Stripe (test mode).

The project is built step by step. The architecture, the decisions and every development step are in [docs/PLAN.md](docs/PLAN.md).

## Architecture

```
  .http files, browser, Angular app (localhost:4200)
              │  http://localhost:8080/api/...
              ▼
  gateway :8080 ── checks the token, CORS, Swagger UI, routes by path (finds the services in Eureka)
     │
     ├─ /api/products, /api/categories ─► catalog :8081   Postgres "catalog" + Redis cache
     ├─ /api/cart ──────────────────────► cart    :8082   Redis
     └─ /api/orders ────────────────────► order   :8083   Postgres "orders"
                                           │ REST (its own token): cart, catalog /internal, payment /internal
                                           ▼
                                         payment :8084   Postgres "payments" ◄── Stripe webhooks (stripe listen)
                                         notification :8085 (no database) ──SMTP──► Mailpit

  Around them: config-server :8888 (settings from config-repo/), eureka-server :8761 (who runs where),
  Keycloak :8180 (logins and tokens), Kafka :9092 (events), Mailpit :8025 (emails)
```

A purchase, from the services' point of view (a choreography saga: every service reacts to events, nobody steers):

1. **Checkout** (`POST /api/orders`): order reads the cart, saves a draft, has catalog reserve the stock, gets a
   Stripe payment page from payment, and publishes `OrderPlaced`. cart then removes the ordered products.
2. **Paid**: Stripe tells payment (webhook), payment publishes `PaymentSucceeded`, order becomes `PAID` and publishes
   `OrderPaid`. catalog confirms the stock, notification emails the customer.
3. **Not paid**: the page expires after 31 minutes, payment publishes `PaymentFailed`, order becomes `CANCELLED` and
   publishes `OrderCancelled`, catalog gives the stock back. A checkout that broke off half-way (503) leaves a draft
   that order cancels after 5 minutes, with the same `OrderCancelled`.

What keeps it reliable: events are written in the same database transaction as the change they report and sent by
a relay (transactional outbox, in order and payment); consumers remember the events they handled (`processed_event`,
in order and catalog), so a repeat changes nothing; messages that can never work go to a dead letter topic
(`<topic>.<consumer group>.DLT`); order's calls to catalog and payment have a retry and a circuit breaker.
The details, decisions and every development step: [docs/PLAN.md](docs/PLAN.md).

## Requirements

- JDK 25
- Docker Desktop
- For payments: a Stripe account in test mode and the Stripe CLI (see "Stripe (test mode)" below)
- For the frontend: Node.js 24 with npm

## Infrastructure

```shell
docker compose -f docker/compose.yml up -d     # start (Postgres on localhost:5433, Redis on 6379, Kafka on 9092, Kafka UI on 8090, Keycloak on 8180, Mailpit on 1025/8025)
docker compose -f docker/compose.yml down      # stop, data is kept
docker compose -f docker/compose.yml down -v   # stop and delete all data
```

## Keycloak

Admin console: http://localhost:8180 (admin / admin). Development users of the `shop` realm:
`alice` / `alice` (role customer) and `bob` / `bob` (role admin).
The confidential client `order-service` (secret `order-service-dev-secret`, development only) gets tokens for
the service itself with the client credentials grant. Its service account has the role `service`, which catalog's
`/internal/**` endpoints require.

The realm is defined in `docker/keycloak/shop-realm.json` and imported when a new Keycloak container starts.
Changes made in the admin console are lost when the container is recreated. To keep them, export the realm
(the signing keys in the export must be removed before committing):

```shell
docker compose -f docker/compose.yml stop keycloak
docker compose -f docker/compose.yml run --rm --no-deps -v "<absolute path>/docker/keycloak:/opt/keycloak/data/export" \
  keycloak export --file /opt/keycloak/data/export/shop-realm.json --realm shop --users same_file
docker compose -f docker/compose.yml up -d keycloak
```

## Redis

Open the Redis command line inside the container, then for example `KEYS *` (every key; fine locally, never on
a production Redis), `GET <key>`, `TTL <key>` (seconds until the key expires) or `FLUSHALL` (delete everything):

```shell
docker exec -it shop-redis redis-cli
```

## Kafka

Kafka UI: http://localhost:8090 (no login). It shows the topics, their messages and the consumer groups with their lag.

Kafka's command-line tools are inside the container, in `/opt/kafka/bin`. Inside the container `localhost:9092`
is Kafka itself. In Git Bash, put `MSYS_NO_PATHCONV=1` in front of each command, otherwise Git Bash turns
`/opt/...` into a Windows path.

```shell
# Topics: list them, or show one topic's partitions
docker exec shop-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
docker exec shop-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --describe --topic <topic>

# Every message of a topic with its partition, offset and key (Ctrl+C stops it)
docker exec shop-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic <topic> \
  --from-beginning --formatter-property print.partition=true --formatter-property print.offset=true \
  --formatter-property print.key=true

# How far a consumer group has read, and its lag (messages it has not read yet)
docker exec shop-kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group <group>
```

## Mailpit

A fake mail server: it accepts every email the services send (SMTP on `localhost:1025`, no login) and delivers none
of them. Every email shows up at http://localhost:8025. notification-service sends the "order paid" emails there
(to the address in the customer's Keycloak account: alice@example.com).
The emails are kept in memory only: restarting the container empties the inbox.

## Stripe (test mode)

payment-service takes payments through Stripe in **test mode**: fake card numbers, no real money. You need:

- A Stripe account. Stay in test mode (or a sandbox); never activate live payments for this project.
- Two **Windows user environment variables** (Start menu -> "Edit environment variables for your account"),
  from the SAME test environment:
  - `STRIPE_SECRET_KEY`: the secret key `sk_test_...` (Dashboard -> Developers -> API keys)
  - `STRIPE_WEBHOOK_SECRET`: the webhook signing secret `whsec_...` of the Stripe CLI (`stripe listen --print-secret`)

  Programs see them only when started afterwards: restart IntelliJ (completely) after setting them.
  The keys never go into git: not into `config-repo/`, and not into `.run/*.run.xml` (those files are committed).
- The Stripe CLI: `winget install Stripe.StripeCli`, then `stripe login` (choose the same environment as the keys).
  Stripe cannot reach `localhost`, so `stripe listen` receives the webhooks and forwards them to payment-service.

Check that the secret key works (cmd; in PowerShell use `$($env:STRIPE_SECRET_KEY)` instead of `%STRIPE_SECRET_KEY%`):

```shell
curl.exe https://api.stripe.com/v1/balance -u "%STRIPE_SECRET_KEY%:"
```

Receive Stripe's webhooks while payment-service runs (in a terminal of its own; it forwards only the two events
payment handles, and its webhook secret must be the one in `STRIPE_WEBHOOK_SECRET`):

```shell
stripe listen --events checkout.session.completed,checkout.session.expired --forward-to localhost:8084/webhooks/stripe
```

Let a waiting payment page expire at once instead of after 31 minutes: `stripe checkout sessions expire cs_test_...`.
Send an earlier event again (for example one that arrived while payment-service was not running):
`stripe events resend evt_...`.

Test cards (any future expiry date, any CVC): `4242 4242 4242 4242` succeeds, `4000 0000 0000 0002` is declined,
`4000 0025 0000 3155` asks for 3-D Secure.

## Running a service locally

Start in this order:

1. **config-server** (8888): every other application loads its settings from it (addresses, passwords, timeouts
   in `config-repo/`) and does not start without it. Run it from the project folder, because it reads
   `./config-repo`. Check what a service gets with http://localhost:8888/catalog-service/dev.
2. **eureka-server** (8761): the registry where the services sign in. Dashboard: http://localhost:8761
3. The services.
4. **gateway** (8080): the single entry point; every request from outside goes through it (see below).

Run each service with the `dev` profile (the IntelliJ run configurations in `.run/` already do this).
It gives the service the addresses of the local infrastructure (`config-repo/*-dev.properties`), and catalog
and order also get demo data (products; orders for alice) and SQL logging. Without a profile a service stops at
startup, because it has no addresses.
From a terminal:

```shell
java -jar config-server/target/config-server-0.0.1-SNAPSHOT.jar                                    # port 8888, first
java -jar eureka-server/target/eureka-server-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev       # port 8761, second
java -jar catalog-service/target/catalog-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev   # port 8081
java -jar cart-service/target/cart-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev         # port 8082
java -jar order-service/target/order-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev       # port 8083
java -jar payment-service/target/payment-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev   # port 8084
java -jar notification-service/target/notification-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev  # port 8085
java -jar gateway/target/gateway-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev                            # port 8080, last
```

Services call each other by name (cart calls `http://catalog-service`); Eureka knows where the instances run.
To see load balancing, start a second catalog: the run configuration "catalog-service (2nd instance, 8091)", or
`--server.port=8091` from a terminal. Cart's calls then alternate between the two.

The **gateway** (http://localhost:8080) is the single entry point for clients. It finds the services through Eureka and
forwards by path, without the `/api` prefix:

| Path | Service |
|---|---|
| `/api/products/**`, `/api/categories/**` | catalog-service |
| `/api/cart/**` | cart-service |
| `/api/orders/**` | order-service |

Anything else, `/internal/**` included, never reaches a service. Services call each other directly, not through it.

The gateway checks every token itself (as the services still do): without a valid one, only `GET` on products and
categories gets through (401 otherwise). Roles stay the services' business. Browsers may call the API from
`http://localhost:4200` (the Angular app, CORS); the allowed origins are in `config-repo/gateway-dev.properties`.

Requests for every service are in `http/` (IntelliJ HTTP Client). Cart and order requests log in as `alice`
(customer), catalog changes as `bob` (admin). `http/purchase.http` follows one order through every service,
`http/failures.http` shows what happens when something goes wrong.

## API documentation

One Swagger UI for the whole API, in the gateway: http://localhost:8080/swagger-ui.html (choose catalog, cart or
order at the top). Each service describes its own API (`/v3/api-docs`); the gateway fetches the descriptions through
`/api/docs/<service>`. "Try it out" sends the requests through the gateway. "Authorize" logs in with Keycloak
(alice / alice for cart and order, bob / bob to change the catalog).

## Frontend

The Angular app is in `frontend/` (details in [frontend/README.md](frontend/README.md)). It calls the API through
the gateway, so start the backend first.

```shell
cd frontend
npm install      # the first time, and after package.json changes
npm start        # http://localhost:4200
```

Anyone can browse the products. "Log in" goes to Keycloak: `alice` / `alice` is a customer (cart, checkout with
Stripe's test card `4242 4242 4242 4242`, "My orders"), `bob` / `bob` an admin ("Admin": products and categories).
Payments need `stripe listen` running, like in the `.http` walkthrough; without it an order waits for its payment
until the Stripe page expires.

## Build

```shell
./mvnw verify        # Git Bash, Linux, macOS
mvnw.cmd verify      # Windows Command Prompt / PowerShell
```

The tests start their own Postgres, Redis, Kafka and Mailpit in Docker (Testcontainers), so Docker must be running.
They never touch the containers from `docker/compose.yml`. They do not need config-server either: they read
`config-repo/` directly (see `src/test/resources/config/application.properties` in each module). At most three
Spring test contexts (and their containers) are kept at a time (`spring.test.context.cache.maxSize` in the root
`pom.xml`), so Docker is not overloaded.

## Troubleshooting

| What you see | Why, and what to do |
|---|---|
| A service stops at startup: `Could not locate PropertySource` | config-server is not running. Start it first, from the project folder (it reads `./config-repo`). |
| 503 "temporarily unavailable" right after starting a service | Eureka does not know the new instance yet (up to about 30 s), or order's circuit breaker is open (its log: `Circuit breaker ... CLOSED to OPEN`; it tries again after 10 s). |
| 401 from the gateway | No token, or an expired one: log in again (`{{$auth.token(...)}}` in the `.http` files does it). 404: no route for that path (only `/api/products`, `/api/categories`, `/api/cart`, `/api/orders`). |
| The order stays `PENDING_PAYMENT` after paying | Stripe's webhook did not arrive. Is `stripe listen` running? Does its window show `<-- [200]`? A `[400]` means `STRIPE_WEBHOOK_SECRET` is not the secret `stripe listen` prints: set it, restart IntelliJ **completely**, then resend the missed event (`stripe events list`, `stripe events resend evt_...`). |
| No email | Emails go to Mailpit (http://localhost:8025), never to a real inbox. Is notification-service running? If not, `OrderPaid` waits in Kafka (Kafka UI: consumer group `notification-service` has a lag) and the email goes out when it starts. Restarting Mailpit empties it. |
| An event seems to get lost | Kafka UI: the dead letter topic `<topic>.<group>.DLT` holds what a consumer could never handle, with the reason in its headers. In order's or payment's database, `outbox_event` rows with an empty `published_at` are waiting for Kafka. |
| Angular app: "Invalid parameter: redirect_uri" after "Log in" | Your Keycloak container was created before step 12.4. Add `http://localhost:4200/*` in the admin console (Clients, shop-web, Valid redirect URIs), or recreate the container as below. |
| Swagger UI: "Invalid parameter: redirect_uri" | Your Keycloak container was created before step 11.3. Add `http://localhost:8080/swagger-ui/oauth2-redirect.html` in the admin console (Clients, shop-web, Valid redirect URIs), or recreate the container (`docker compose -f docker/compose.yml up -d --force-recreate keycloak`; users created in the console are lost). |
| Every token is rejected after recreating Keycloak | A new container has new signing keys: log in again. |
| Docker Desktop: "Unexpected WSL error" | WSL itself is stuck (often a half-finished WSL update). Use Restart (not Shut down: Fast Startup keeps the stuck state), then in an admin terminal `wsl --update`. |
| Tests fail with "Timed out waiting for ..." for a container | Docker is overloaded or slow: close other containers, or restart Docker Desktop, and run the tests again. |
