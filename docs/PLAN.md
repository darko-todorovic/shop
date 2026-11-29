# Shop: Development Plan

An e-commerce learning project built from microservices. We build it **step by step**, and each step is small enough to study every line.

**Current step:** 13.1 (optional)

---

## Contents

1. [How we work](#1-how-we-work)
2. [Prerequisites](#2-prerequisites)
3. [Technology stack](#3-technology-stack)
4. [Architecture](#4-architecture)
5. [Services](#5-services)
6. [Ports](#6-ports)
7. [Communication between services](#7-communication-between-services)
8. [Security (Keycloak)](#8-security-keycloak)
9. [Data and state](#9-data-and-state)
10. [Repository layout](#10-repository-layout)
11. [Running everything](#11-running-everything)
12. [Decisions and why](#12-decisions-and-why)
13. [Development steps](#13-development-steps)

---

## 1. How we work

Each step follows the same routine:

1. **Claude writes only that step's code.** One idea per step, usually 1–3 files.
2. **Claude explains** every new file and every line that matters, and why it exists.
3. **You run it.** Claude tells you exactly what to check: an endpoint, a table, a log line, a dashboard.
4. **You ask questions** until everything is clear.
5. **Claude commits** with a message that starts with the step number, e.g. `Step 1.2: Connect to Postgres and add first Flyway migration`.
6. The step is ticked off in this file and **Current step** at the top is updated.

The project builds and runs at the end of every step.

---

## 2. Prerequisites

| What | Needed from | Status / note |
|---|---|---|
| JDK 25 | Step 0.1 | Installed |
| IntelliJ IDEA | Step 0.1 | 2025.1.2 Ultimate installed, so the HTTP Client and Database tools are available. **Update to the latest version** recommended: 2025.1 is older than Java 25 and Spring Boot 4 |
| Git | Step 0.1 | Installed |
| Docker Desktop | Step 0.2 | Installed. Start it manually before working |
| Stripe account (free) + Stripe CLI | Phase 8 | Test mode only, no real money |
| Node.js + npm (through nvm) | Phase 12 | Node 24.22.3 with npm 11.19.1, installed with `nvm install 24` |

> The **ticketing** project's Docker containers use some of the same ports (Postgres 5433, for example). Stop them before starting this project's containers.

---

## 3. Technology stack

We use the latest stable versions available when step 0.1 is done, and record them in the root `pom.xml`.

| Area | Technology |
|---|---|
| Language / build | Java 25, Maven (multi-module, Maven Wrapper) |
| Framework | Spring Boot, Spring Cloud (the release train that matches the Spring Boot version) |
| Database | PostgreSQL (Docker), Spring Data JPA / Hibernate |
| Database migrations | Flyway |
| Configuration | Spring Cloud Config Server (native backend, a `config-repo/` folder) |
| Service discovery | Netflix Eureka (Spring Cloud Netflix) + Spring Cloud LoadBalancer |
| Sync calls | `RestClient` with `@HttpExchange` interfaces |
| Async messaging | Apache Kafka (KRaft mode, Docker), Spring for Apache Kafka |
| Cache / storage | Redis (Docker), Spring Cache, Spring Data Redis |
| Security | Keycloak (Docker), Spring Security OAuth2 Resource Server + OAuth2 Client |
| Payments | Stripe in test mode (`stripe-java`, Stripe Checkout, Stripe CLI for webhooks) |
| Email | Spring Mail + Mailpit (Docker, catches all emails locally) |
| API gateway | Spring Cloud Gateway |
| API docs | springdoc-openapi (Swagger UI) |
| Resilience | Resilience4j (retry, circuit breaker) |
| Testing | JUnit 5, Mockito, Testcontainers (Postgres, Redis, Kafka), WireMock, Awaitility, Spring Security Test |
| Manual testing | IntelliJ HTTP Client (`.http` files), Kafka UI |
| Frontend | Angular (Phase 12) |

---

## 4. Architecture

```
┌──────────────────────── your machine (run from IntelliJ) ────────────────────────┐
│                                                                                  │
│   config-server :8888        eureka-server :8761                                 │
│   (settings for all)         (service phone book)                                │
│                                                                                  │
│                              gateway :8080                                       │
│        ┌──────────────┬──────────────┼──────────────┬───────────────┐            │
│        ▼              ▼              ▼              ▼               ▼            │
│   catalog :8081   cart :8082    order :8083    payment :8084   notification :8085│
│                                                                                  │
│   Angular dev server :4200 (Phase 12)                                            │
└──────────────────────────────────────────────────────────────────────────────────┘
┌────────────────────────────────── Docker ────────────────────────────────────────┐
│   Postgres :5433    Redis :6379    Kafka :9092    Kafka UI :8090                 │
│   Keycloak :8180    Mailpit :8025 (UI) / :1025 (SMTP)                            │
└──────────────────────────────────────────────────────────────────────────────────┘
        Stripe (cloud, test mode) ──webhooks──► Stripe CLI ──► payment-service
```

**Startup order:** Docker containers → config-server → eureka-server → business services → gateway.

---

## 5. Services

| Service | Responsible for | Storage | Calls (sync) | Publishes (Kafka) | Consumes (Kafka) |
|---|---|---|---|---|---|
| **config-server** | Serving settings to all services | `config-repo/` folder | — | — | — |
| **eureka-server** | Registry of running service instances | in memory | — | — | — |
| **gateway** | Single entry point, routing, CORS, JWT check | none | all services (through Eureka) | — | — |
| **catalog-service** | Products, categories, stock | Postgres `catalog` + Redis cache | — | — | OrderPaid, OrderCancelled |
| **cart-service** | Shopping carts | **Redis only** | → catalog | — | OrderPlaced |
| **order-service** | Orders, checkout | Postgres `orders` | → cart, → catalog, → payment | OrderPlaced, OrderPaid, OrderCancelled | PaymentSucceeded, PaymentFailed |
| **payment-service** | Stripe integration, payments | Postgres `payments` | → Stripe API | PaymentSucceeded, PaymentFailed | — (receives Stripe webhooks) |
| **notification-service** | Emails to customers | none | — | — | OrderPaid |

---

## 6. Ports

| Port | What | Runs in |
|---|---|---|
| 8080 | gateway | IntelliJ |
| 8081 | catalog-service (second instance for the load-balancing demo: 8091) | IntelliJ |
| 8082 | cart-service | IntelliJ |
| 8083 | order-service | IntelliJ |
| 8084 | payment-service | IntelliJ |
| 8085 | notification-service | IntelliJ |
| 8888 | config-server | IntelliJ |
| 8761 | eureka-server (dashboard) | IntelliJ |
| 4200 | Angular dev server | terminal |
| 5433 | PostgreSQL (5432 is taken by the local Windows PostgreSQL) | Docker |
| 6379 | Redis | Docker |
| 9092 | Kafka | Docker |
| 8090 | Kafka UI | Docker |
| 8180 | Keycloak | Docker |
| 8025 / 1025 | Mailpit web UI / SMTP | Docker |

---

## 7. Communication between services

**Rule of thumb:** use a **sync call** when the caller needs the answer right now. Use **Kafka** when other services just react to something that happened.

### Sync calls (RestClient + `@HttpExchange`)

| From → To | Endpoint | Why sync | Authentication |
|---|---|---|---|
| cart → catalog | `GET /products/{id}` | Needs the product's current name and price | None (public endpoint) |
| order → cart | `GET /cart` | Needs the cart contents to build the order | **Token relay** (the user's own JWT) |
| order → catalog | `POST /internal/stock-reservations` | Checkout must fail right away if stock is missing | **Client credentials** (order-service's own token) |
| order → payment | `POST /internal/checkout-sessions` | Needs the Stripe payment URL to return to the user | **Client credentials** |
| payment → Stripe | Stripe API | Creates the hosted payment page | Stripe secret key |

Until Phase 5, cart reaches catalog through a fixed `localhost:8081` address. From step 5.4 on, every call goes through Eureka by service name, e.g. `http://catalog-service`.

### Async events (Kafka)

There is one topic per event type. The key is always `orderId`, so all events of one order stay in order. Every event also carries an `eventId` (UUID) and `occurredAt`.

| Event | Topic | Producer | Consumers | Main content |
|---|---|---|---|---|
| OrderPlaced | `orders.placed` | order | cart | orderId, customerId, items |
| OrderPaid | `orders.paid` | order | catalog, notification | orderId, customerId, customerEmail, items, total |
| OrderCancelled | `orders.cancelled` | order | catalog | orderId, reason |
| PaymentSucceeded | `payments.succeeded` | payment | order | orderId, paymentId, amount |
| PaymentFailed | `payments.failed` | payment | order | orderId, reason |

Each service has **its own copy** of the event classes it uses. There is no shared library.

### Checkout flow

1. The customer logs in through Keycloak and gets a JWT.
2. They browse products in catalog. Reads come from the Redis cache.
3. They add items to the cart. Cart asks catalog for the current price **(sync)** and saves the cart in Redis.
4. They check out with `POST /orders`. order-service:
   1. reads the cart from cart **(sync, token relay)**,
   2. saves the order as a draft (`NEW`, never shown to the customer), which gives it the id that labels the reservation,
   3. reserves stock in catalog **(sync, client credentials)**: then the order becomes `PENDING_PAYMENT`. Out of stock: the draft is deleted and the answer is 409. No answer from catalog: the draft stays `NEW` (catalog may have reserved), and the answer is 503,
   4. asks payment to create a Stripe Checkout Session **(sync)** and returns `checkoutUrl`,
   5. publishes `OrderPlaced` **(Kafka)**, and cart removes the ordered products when it receives it.
5. The customer pays on Stripe's own page with the test card `4242 4242 4242 4242`.
6. Stripe sends a webhook to payment through the Stripe CLI. Payment checks the signature and publishes `PaymentSucceeded`.
7. order marks itself `PAID` and publishes `OrderPaid`.
   - catalog confirms the reservation, so the stock is taken for good.
   - notification sends the confirmation email (visible in Mailpit).
8. If the customer never pays, the Stripe session expires after 30 minutes. Payment publishes `PaymentFailed`, order becomes `CANCELLED` and publishes `OrderCancelled`, and catalog releases the reserved stock.

### Order status

```
NEW ──stock reserved──► PENDING_PAYMENT ──PaymentSucceeded──► PAID
 │                             │
 │                             └──────PaymentFailed────────► CANCELLED
 └──PaymentFailed, or abandoned (9.3)────────────────────────► CANCELLED
```

`NEW` is a draft during checkout: saved, but its stock is not reserved yet. Customers never see it.
An order exists for its customer from the moment it is placed (`placed_at`, set on `PENDING_PAYMENT`): a draft the clean-up cancels (9.3) was never placed, and "my orders" does not show it.
`PAID` and `CANCELLED` are final. Any other change (paid after cancelled, cancelled after paid, …) is refused.

### Stock reservation status (in catalog)

```
RESERVED ──OrderPaid──► CONFIRMED
    │
    └───OrderCancelled──► RELEASED
```

---

## 8. Security (Keycloak)

| Item | Value |
|---|---|
| Realm | `shop` |
| Realm roles | `customer`, `admin`, `service` |
| Demo users | `alice` (customer), `bob` (admin), with dev-only passwords stored in the realm export |
| Client `shop-web` | Public client, authorization code + PKCE. Used by the IntelliJ HTTP Client, Swagger UI and Angular |
| Client `order-service` | Confidential client, client credentials. Its service account has the `service` role |

**Access rules**

| Endpoints | Who can call them |
|---|---|
| `GET` catalog products and categories | Everyone, no login |
| Catalog create / update / delete | `admin` |
| Cart, placing orders, "my orders" | `customer` (users see only their own data, checked by the JWT `sub` claim) |
| `/internal/**` in catalog and payment | `service` (other services only, never routed by the gateway) |
| `/webhooks/stripe` | No JWT, but the Stripe signature is checked on every request |

All services check JWTs themselves (with the issuer `http://localhost:8180/realms/shop`). The gateway checks them too, which is "defense in depth".

---

## 9. Data and state

| Database (one Postgres container) | Owner | Planned tables |
|---|---|---|
| `catalog` | catalog-service | `category`, `product`, `stock_reservation`, `processed_event` |
| `orders` | order-service | `orders`, `order_item`, `outbox_event`, `processed_event` |
| `payments` | payment-service | `payment`, `stripe_event`, `outbox_event` |

| Redis data | Owner | Purpose |
|---|---|---|
| `products::*` cache entries | catalog-service | Cached product reads, with an expiry time |
| `categories::all` cache entry | catalog-service | The cached list of categories, with an expiry time |
| `cart:{userId}` hashes | cart-service | The cart itself (main storage), expires after 7 days |

- **No service reads another service's database.**
- The schema is owned by Flyway. Hibernate only checks it (`ddl-auto=validate`).
- **Money:** `BigDecimal`, with a single currency (EUR). Amounts are converted to cents only when talking to Stripe.
- `order_item` keeps a **copy** of the product name and price at the moment of purchase.

---

## 10. Repository layout

```
shop/
├── pom.xml                      # parent: Java version, Spring Boot & Spring Cloud versions, module list
├── mvnw, mvnw.cmd, .mvn/        # Maven Wrapper
├── README.md
├── docs/
│   └── PLAN.md                  # this file
├── docker/
│   ├── compose.yml              # Postgres, Redis, Kafka, Kafka UI, Keycloak, Mailpit
│   ├── postgres/init.sql        # creates the catalog, orders, payments databases
│   └── keycloak/shop-realm.json # realm export, imported on startup
├── config-repo/                 # files served by config-server
│   ├── application.properties   # shared by all services
│   ├── catalog-service.properties
│   └── ...
├── http/                        # IntelliJ HTTP Client requests
│   ├── http-client.env.json
│   └── catalog.http, cart.http, ...
├── config-server/
├── eureka-server/
├── gateway/
├── catalog-service/
├── cart-service/
├── order-service/
├── payment-service/
├── notification-service/
└── frontend/                    # Angular (Phase 12)
```

Inside a service, code is grouped **by feature**, not by layer:

```
catalog-service/src/main/java/com/shop/catalog/
├── CatalogApplication.java
├── product/        # ProductController, ProductService, Product, ProductRepository, DTOs
├── category/
├── stock/
├── error/          # our exceptions + the global error handler
└── config/         # security, etc.
```

---

## 11. Running everything

1. Start Docker Desktop. Stop the ticketing containers if they are running.
2. `docker compose -f docker/compose.yml up -d`
3. In IntelliJ, start **config-server**, then **eureka-server**. An IntelliJ compound run configuration will start everything in the right order.
4. Start the business services: catalog, cart, order, payment, notification.
5. Start the **gateway**.
6. When testing payments: `stripe listen --forward-to localhost:8084/webhooks/stripe`
7. Frontend (Phase 12): `npm start` in `frontend/`

| Dashboard | URL |
|---|---|
| Eureka | http://localhost:8761 |
| Config of a service | http://localhost:8888/catalog-service/default |
| Kafka UI | http://localhost:8090 |
| Keycloak admin | http://localhost:8180 |
| Mailpit | http://localhost:8025 |
| Swagger UI (per service) | http://localhost:8081/swagger-ui.html, ... |
| Swagger UI (combined, Phase 11) | http://localhost:8080/swagger-ui.html |

---

## 12. Decisions and why

| Decision | Why |
|---|---|
| Microservices, not a modular monolith | To learn distributed patterns: discovery, sync calls versus messaging, sagas, outbox |
| Services run on the host from IntelliJ, infrastructure in Docker | Easy debugging. Everything uses `localhost`, so the token issuer address matches everywhere |
| Postgres in Docker on 5433 | The local Windows PostgreSQL uses 5432. Testcontainers needs Docker anyway |
| One database per service (in one container) | Each service owns its data. Other services ask the owner instead of reading its tables |
| Config Server + Eureka | Ready for running services on different machines later. Introduced **after** cart-service, so you see the problem (copied settings, a hard-coded URL) first |
| Config Server with a native folder | Simple to start with. It can move to a Git repository later (Phase 13) |
| `config-repo/` in layers | `application.properties` (all services), `{service}.properties`, and per environment `application-dev` / `{service}-dev`. Addresses and credentials live **only** in the environment files: a service started without a profile fails loudly instead of using a wrong address |
| Secrets (Stripe keys) in environment variables | Secrets never go into git, `config-repo/` or the committed `.run/` files; locally they are Windows user environment variables |
| `RestClient` + `@HttpExchange` | Modern, declarative HTTP clients. OpenFeign is only in maintenance mode |
| One Kafka topic per event type | Easy to follow in Kafka UI. No need to branch on the event type when reading |
| Each service owns its event classes | No coupling through a shared jar. Services agree on the JSON shape, not on Java classes |
| Choreography saga | Services react to each other's events. order-service coordinates only the sync part of checkout |
| Two kinds of service-to-service authentication | You learn both token relay (order → cart) and client credentials (order → catalog, payment) |
| Stripe Checkout (hosted page) | We never handle card data |
| Redis used two ways | As a cache in catalog, and as the main storage in cart |
| Gateway built late | Learn each service directly first, then add the single entry point |
| No Lombok, no MapStruct | Nothing generated or hidden. Every line can be read and studied |
| `.properties` files for Spring settings, not YAML | Your preference. Applies to every service and to `config-repo/` (Docker Compose stays YAML, as it has no alternative) |
| Package by feature | Code that changes together stays together |
| Services share no code | Small pieces such as the Keycloak role converter and event records are copied into each service. A shared library would tie every service to one release: a change in it means rebuilding and redeploying all of them together |
| Single currency (EUR), `BigDecimal` | Keeps the money logic simple. Stripe gets cents |
| Angular frontend last | The API is complete and stable before the UI is built on top of it |
| Angular Material only, no Tailwind | One styling system to learn. Material already has the components a shop needs (toolbar, card, paginator, form field, table, dialog, snackbar); page layout is a few lines of plain CSS per component |

---

## 13. Development steps

**Learn** lists the main ideas each step teaches.

### Phase 0: Setup

- [x] **0.1 Repository skeleton**
  Build: git repository, `.gitignore`, root `pom.xml` (aggregator, Java 25, Spring Boot parent, Spring Cloud BOM), Maven Wrapper, `README.md`, first commit (including this plan). Check your IntelliJ edition.
  Learn: Maven multi-module projects, parent vs aggregator POM, BOMs and dependency management.

- [x] **0.2 Postgres in Docker**
  Build: `docker/compose.yml` with Postgres on 5433, an init script that creates the `catalog`, `orders` and `payments` databases and their users. Connect from IntelliJ's Database tool.
  Learn: Docker Compose services, port mapping, volumes, init scripts, database-per-service.

### Phase 1: catalog-service, the first microservice

- [x] **1.1 First Spring Boot app**
  Build: `catalog-service` module, main class, `application.properties` (port 8081), `GET /ping`, IntelliJ run configuration.
  Learn: what `@SpringBootApplication` does, auto-configuration, the embedded Tomcat.

- [x] **1.2 Database connection and the first Flyway migration**
  Build: datasource settings, `V1__create_catalog_tables.sql` (`category`, `product`).
  Learn: how Flyway versions the schema, the `flyway_schema_history` table, why an applied migration is never edited.

- [x] **1.3 JPA entities and repositories**
  Build: `Category` and `Product` entities, Spring Data repositories, `ddl-auto=validate`.
  Learn: entity mapping, `@ManyToOne`, lazy loading, how a repository interface becomes working code.

- [x] **1.4 Read endpoints**
  Build: `GET /products`, `GET /products/{id}`, `GET /categories`; DTO records; the first `.http` file.
  Learn: the controller → service → repository layers, why DTOs and not entities in the API.

- [x] **1.5 Paging, sorting, filtering, search**
  Build: `Pageable` parameters, filter by category, search by name, stable JSON for pages.
  Learn: Spring Data paging, query methods, query parameters.

- [x] **1.6 Create, update, delete + validation**
  Build: `POST`, `PUT` and `DELETE` for products and categories, request DTOs with Bean Validation.
  Learn: `@Valid`, constraint annotations, HTTP status codes (201, 204), the `Location` header.

- [x] **1.7 Error handling**
  Build: `@RestControllerAdvice`, a `NotFoundException`, `ProblemDetail` responses.
  Learn: RFC 9457 problem details, consistent error responses.

- [x] **1.8 Demo data for development**
  Build: a dev-only Flyway location (`db/dev`) with sample categories and products, turned on by the `dev` profile.
  Learn: Spring profiles, Flyway locations, keeping demo data out of production.

- [x] **1.9 Integration tests with Testcontainers**
  Build: `@SpringBootTest` with a Postgres container (`@ServiceConnection`), repository and API tests.
  Learn: why a real database beats H2 in tests, the container lifecycle.

- [x] **1.10 Web-layer tests**
  Build: `@WebMvcTest` + `MockMvcTester` with a mocked service.
  Learn: test slices, what to test where (the test pyramid).

- [x] **1.11 API docs**
  Build: springdoc-openapi, Swagger UI, `@Tag` / `@Operation` descriptions.
  Learn: the OpenAPI spec, `/v3/api-docs`, docs generated from code.

### Phase 2: Security with Keycloak

- [x] **2.1 Keycloak in Docker**
  Build: Keycloak in compose (:8180). In the admin console, create realm `shop`, roles `customer` and `admin`, users `alice` and `bob`, and client `shop-web`.
  Learn: realms, clients, roles, users, OIDC discovery (`.well-known/openid-configuration`).

- [x] **2.2 Getting and reading tokens**
  Build: OAuth2 settings for the IntelliJ HTTP Client (authorization code + PKCE) in `http-client.env.json`.
  Learn: the authorization code flow, access / refresh / ID tokens, JWT claims (`sub`, `iss`, `exp`, `realm_access`).

- [x] **2.3 catalog-service as a resource server**
  Build: `SecurityFilterChain` where `GET` is public and writes need `admin`; convert Keycloak roles to Spring authorities.
  Learn: how a JWT is validated (signature through JWKS, issuer, expiry), stateless security, 401 vs 403.

- [x] **2.4 Realm export, security tests, Swagger login**
  Build: `docker/keycloak/shop-realm.json` imported on startup; tests with mock JWTs; OAuth2 login in Swagger UI.
  Learn: reproducible infrastructure, testing security without a running Keycloak.

### Phase 3: Redis as a cache

- [x] **3.1 Redis in Docker + caching products**
  Build: Redis in compose; `@Cacheable` for product reads, `@CacheEvict` on writes, expiry time, JSON values.
  Learn: the cache-aside pattern, cache invalidation, inspecting keys with `redis-cli`.

- [x] **3.2 Cache test**
  Build: a Testcontainers Redis test proving the second read doesn't hit the database.
  Learn: testing caching behaviour.

### Phase 4: cart-service, Redis as storage and the first sync call

- [x] **4.1 cart-service skeleton with security**
  Build: a new module (port 8082) with a resource server; endpoints need `customer`.
  Learn: what a second service duplicates. Copying code vs a shared library, and why we copy.

- [x] **4.2 Cart stored in Redis**
  Build: `cart:{userId}` hash with one field per product and a 7-day expiry; `GET /cart`, `PUT /cart/items/{productId}`, `DELETE /cart/items/{productId}`, `DELETE /cart`.
  Learn: Redis data types (hash), `RedisTemplate`, expiry (TTL), user identity from the JWT.

- [x] **4.3 First sync call: cart → catalog**
  Build: a `CatalogClient` `@HttpExchange` interface and a `RestClient` configuration; the URL is hard-coded to `localhost:8081` for now.
  Learn: declarative HTTP clients, mapping JSON responses.

- [x] **4.4 When the call fails**
  Build: unknown product → a clear 4xx answer; connect and read timeouts; catalog down → 503.
  Learn: never call without a timeout, turning remote errors into your own API errors.

- [x] **4.5 Tests**
  Build: WireMock pretends to be catalog; Testcontainers provides Redis.
  Learn: testing a service in isolation from the services it calls.

### Phase 5: Config Server and Eureka

- [x] **5.1 Config Server**
  Build: `config-server` module (:8888) with a native `config-repo/` folder; move catalog's settings there; catalog reads them through `spring.config.import`.
  Learn: central configuration, the `/{application}/{profile}` endpoint, which setting wins when two sources disagree.

- [x] **5.2 All settings in the config repo**
  Build: move cart's settings; shared `application.properties` vs per-service files; profile-specific files; tests run without the Config Server.
  Learn: organizing shared and service-specific settings.

- [x] **5.3 Eureka server**
  Build: `eureka-server` module (:8761) whose settings also come from the Config Server; catalog and cart register.
  Learn: registration, heartbeats, lease expiry, self-preservation mode, the dashboard.

- [x] **5.4 Calls by service name + load balancing**
  Build: load-balanced `RestClient` (`http://catalog-service`); a second catalog instance on 8091.
  Learn: client-side load balancing; watching calls alternate between instances.

- [x] **5.5 Live config refresh**
  Build: Actuator, `@ConfigurationProperties` / `@RefreshScope`, `POST /actuator/refresh`.
  Learn: changing a setting without a restart, and what can and can't be refreshed.

### Phase 6: order-service and checkout with sync calls

- [x] **6.1 order-service skeleton and data model**
  Build: a new module (8083, Config Server and Eureka from the start); Flyway tables `orders` and `order_item`; entities and a status enum.
  Learn: an aggregate (an order and its items), why the price is copied, `BigDecimal` for money.

- [x] **6.2 "My orders"**
  Build: `GET /orders`, `GET /orders/{id}`, returning only the caller's own orders.
  Learn: authorization based on data (not only roles), 404 vs 403 for another user's order.

- [x] **6.3 order → cart with token relay**
  Build: a `CartClient` that forwards the user's JWT.
  Learn: token relay, and when it is the right choice.

- [x] **6.4 Stock reservation in catalog**
  Build: a new migration with a `stock_reservation` table; `POST /internal/stock-reservations` (all or nothing per order); `@Version` on product.
  Learn: overselling and race conditions, optimistic vs pessimistic locking, transactions.

- [x] **6.5 Service-to-service authentication**
  Build: Keycloak client `order-service` (client credentials, `service` role); `RestClient` gets and attaches the token automatically; catalog `/internal/**` requires `service`.
  Learn: the client credentials grant, token caching, service accounts.

- [x] **6.6 Checkout: `POST /orders`**
  Build: read the cart → save a draft (`NEW`) → reserve stock → `PENDING_PAYMENT`; 409 when something is out of stock (the draft is deleted), 503 when catalog does not answer (the draft stays).
  Learn: coordinating sync calls, what can go wrong between the steps (a preview of sagas).

- [x] **6.7 Checkout tests**
  Build: WireMock for cart and catalog, Testcontainers Postgres, mock JWTs.
  Learn: testing a flow that depends on several services.

### Phase 7: Kafka

- [x] **7.1 Kafka and Kafka UI in Docker**
  Build: Kafka in KRaft mode (no ZooKeeper) and Kafka UI in compose; practice with Kafka's command-line tools.
  Learn: broker, topic, partition, offset, consumer group, retention, listeners (Docker vs host).

- [x] **7.2 Publishing OrderPlaced**
  Build: `KafkaTemplate`, JSON serialization, key = `orderId`, the topic created through a `NewTopic` bean; shared Kafka settings in `config-repo`; a Kafka that is down delays checkout by at most 3 s (`max.block.ms`) and never fails it.
  Learn: how a producer works (the request thread vs the sender thread), keys and ordering, acknowledgements.

- [x] **7.3 Consuming OrderPlaced in cart**
  Build: `@KafkaListener` with a group id and its own copy of the event record; removes the ordered products from the cart (whatever was added after checking out stays).
  Learn: consumer groups, committing offsets, why services don't share event classes.

- [x] **7.4 When consuming fails**
  Build: `DefaultErrorHandler` with backoff, a dead letter topic, a "poison pill" (broken message) demo.
  Learn: retryable vs non-retryable errors, dead letter topics.

- [x] **7.5 Kafka tests**
  Build: Testcontainers Kafka + Awaitility for producer and consumer tests.
  Learn: testing asynchronous code.

- [x] **7.6 Idempotent checkout**
  Build: `POST /orders` takes an `Idempotency-Key` header (a UUID per checkout attempt, stored with the order, unique); the same key again returns the order already placed instead of placing another.
  Learn: why a double-click or a client's retry can place two orders while the cart is emptied asynchronously, idempotency keys (as in Stripe's API).

### Phase 8: payment-service and Stripe

- [x] **8.1 Stripe setup**
  Build: Stripe test account (test mode or a sandbox), secret key and webhook secret as Windows user environment variables (not in the IntelliJ run configurations: `.run/` is committed), Stripe CLI login.
  Learn: test mode, publishable vs secret keys, keeping secrets out of git.

- [x] **8.2 payment-service skeleton**
  Build: a new module (8084) with Config Server, Eureka and a Flyway `payment` table.
  Learn: (repetition of earlier steps, faster this time).

- [x] **8.3 Creating a Stripe Checkout Session**
  Build: `POST /internal/checkout-sessions` (requires `service`) using `stripe-java`: line items, success and cancel URLs, 30-minute expiry, `orderId` in the metadata.
  Learn: Stripe's hosted checkout page, why we never touch card data.

- [x] **8.4 order → payment during checkout**
  Build: a `PaymentClient` (client credentials); the order stores the session id and returns `checkoutUrl`; pay with `4242 4242 4242 4242`.
  Learn: chaining sync calls, releasing the reservation if payment is unavailable.

- [x] **8.5 Stripe webhooks**
  Build: `POST /webhooks/stripe` with signature verification; `stripe listen --forward-to localhost:8084/webhooks/stripe`; handle `checkout.session.completed` and `checkout.session.expired`; save Stripe event ids so duplicates are ignored.
  Learn: webhooks, HMAC signatures, Stripe's at-least-once delivery.

- [x] **8.6 Payment events + tests**
  Build: publish `PaymentSucceeded` / `PaymentFailed`; tests with signed test payloads and a mocked Stripe API.
  Learn: testing webhook handling.

### Phase 9: Completing the order flow (the saga)

- [x] **9.1 order reacts to payment events**
  Build: consume payment events → `PAID` or `CANCELLED`; publish `OrderPaid` / `OrderCancelled`.
  Learn: allowed status transitions (a state machine), choreography sagas.

- [x] **9.2 catalog confirms or releases stock**
  Build: consume `OrderPaid` → confirm the reservation; `OrderCancelled` → release it; clear the cache.
  Learn: compensating actions.

- [x] **9.3 Clean up stale drafts**
  Build: a `@Scheduled` job in order cancels drafts (`NEW`) older than 5 minutes and publishes `OrderCancelled`, so catalog releases whatever it may have reserved for them.
  Learn: reconciliation, why a timeout leaves the outcome unknown, compensating instead of retrying when the customer was already told "it did not work".

- [x] **9.4 notification-service + Mailpit**
  Build: Mailpit in compose; a new module (8085) with no database that consumes `OrderPaid` and sends an email with Spring Mail.
  Learn: two consumer groups receiving the same event, a service without a database.

- [x] **9.5 Walkthrough: a successful purchase**
  Build: a full purchase script in `http/`.
  Learn: following one order through Eureka, Kafka UI, the databases, Mailpit and the Stripe dashboard.

- [x] **9.6 Walkthrough: failures**
  Build: test an abandoned payment (expired session), out of stock, a service down during checkout, a consumer that is down (its messages wait in Kafka).
  Learn: eventual consistency, what the user sees in each case.

### Phase 10: Reliability

- [x] **10.1 Transactional outbox in order-service**
  Build: a Flyway `outbox_event` table; the event is saved in the same transaction as the order; a scheduled relay publishes it to Kafka.
  Learn: the dual-write problem, at-least-once publishing.

- [x] **10.2 Outbox in payment-service**
  Build: the same pattern again.
  Learn: (repetition).

- [x] **10.3 Idempotent consumers**
  Build: a `processed_event` table (by `eventId`) in the consumers that change data.
  Learn: at-least-once delivery + idempotency = effectively once.

- [x] **10.4 Resilience for sync calls**
  Build: Resilience4j retry and circuit breaker on order → catalog and order → payment.
  Learn: retry storms, circuit breaker states, fallbacks.

### Phase 11: Gateway and docs

- [x] **11.1 Spring Cloud Gateway**
  Build: `gateway` module (:8080), routes by resource (`/api/products/**` → `lb://catalog-service`, `/api/cart/**`, `/api/orders/**`); `.http` files switch to the gateway.
  Learn: edge services, route predicates and filters, finding services through Eureka.

- [x] **11.2 Gateway security and CORS**
  Build: JWT check at the gateway; CORS for `http://localhost:4200`; `/internal/**` never routed.
  Learn: defense in depth, not exposing internal APIs.

- [x] **11.3 Combined API docs + README**
  Build: one Swagger UI in the gateway for all services; `README.md` with the architecture, startup order and troubleshooting.
  Learn: documenting a system for other developers.

### Phase 12: Angular frontend

- [x] **12.1 Angular project**
  Build: an Angular app in `frontend/` (Angular 22: standalone, zoneless, Vitest), dev server on :4200; Angular Material with a toolbar around the pages.
  Learn: the Angular CLI, project structure, standalone components, signals.

- [x] **12.2 Product list**
  Build: a product service with `httpResource`, routing (the page loaded lazily), a product list page with paging; the page number lives in the URL (`?page=1&size=12`).
  Learn: components, routing, calling an API.

- [x] **12.3 Product details, filter, search**
  Build: a details page (`/products/:id`), a category filter, a search box (signal forms); the category and the search text live in the URL too.
  Learn: route parameters, forms.

- [x] **12.4 Login with Keycloak**
  Build: OIDC authorization code + PKCE with `keycloak-angular` (silent `check-sso` on startup); an interceptor that attaches the token to the gateway's API only; route guards; shop-web allows the redirect `http://localhost:4200/*`.
  Learn: how a single-page app logs in, token refresh.

- [x] **12.5 Cart page**
  Build: view and change the cart; "Add to cart" on the product page; the cart's size as a badge in the toolbar (one `CartStore` shared by all three).
  Learn: shared state between components.

- [x] **12.6 Checkout**
  Build: "Checkout" on the cart page (`POST /orders` with an `Idempotency-Key`, the same key again only after no answer at all); redirect to Stripe; the order page (`/orders/:id`) is where Stripe returns (`?payment=success|cancelled`, the return URLs in `config-repo` point to :4200), with "Pay now" while the order waits for its payment.
  Learn: redirect-based payment flows.

- [x] **12.7 My orders**
  Build: an order list (a Material table, paged, the page in the URL) and details page; after `?payment=success` the status refreshes every 3 seconds until it is no longer `PENDING_PAYMENT`.
  Learn: showing eventual consistency in a UI.

- [x] **12.8 Admin pages**
  Build: product and category management (a signal form with validation for products), visible only to `admin`; the cart and "My orders" only for `customer` (bob is only an admin).
  Learn: role-based UI, guards.

### Phase 13 (optional): Several machines

- [ ] **13.1 One service on a second machine or VM**
  Build: Eureka registers by IP address; Kafka advertises an address other machines can reach; Keycloak gets one hostname that everyone uses; addresses change only in `config-repo`; firewall ports opened.
  Learn: what `localhost` was hiding.

- [ ] **13.2 Config repo in Git**
  Build: the Config Server reads from a Git repository instead of a local folder.
  Learn: versioned configuration shared across machines.

### Optional extras

- Distributed tracing: Micrometer Tracing + OpenTelemetry + Jaeger, following one checkout across all services and Kafka
- Spring Cloud Bus: refresh the settings of all services at once through Kafka
- Docker images for the services; running the whole system in Docker
- CI with GitHub Actions (build + tests): `.github/workflows/ci.yml`, two parallel jobs (backend with Maven and Testcontainers, frontend with Vitest and a production build) on every pull request and every push to `main`
