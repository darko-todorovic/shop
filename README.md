# Shop

An e-commerce learning project built from Spring Boot microservices, with Kafka, Keycloak, Redis and Stripe (test mode).

The project is built step by step. The architecture, the decisions and every development step are in [docs/PLAN.md](docs/PLAN.md).

## Requirements

- JDK 25
- Docker Desktop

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
(customer), catalog changes as `bob` (admin).

## Build

```shell
./mvnw verify        # Git Bash, Linux, macOS
mvnw.cmd verify      # Windows Command Prompt / PowerShell
```

The tests start their own PostgreSQL in Docker (Testcontainers), so Docker must be running.
They never touch the database from `docker/compose.yml`. They do not need config-server either: they read
`config-repo/` directly (see `src/test/resources/config/application.properties` in each service).
