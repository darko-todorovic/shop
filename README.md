# Shop

An e-commerce learning project built from Spring Boot microservices, with Kafka, Keycloak, Redis and Stripe (test mode).

The project is built step by step. The architecture, the decisions and every development step are in [docs/PLAN.md](docs/PLAN.md).

## Requirements

- JDK 25
- Docker Desktop

## Infrastructure

```shell
docker compose -f docker/compose.yml up -d     # start (Postgres on localhost:5433)
docker compose -f docker/compose.yml down      # stop, data is kept
docker compose -f docker/compose.yml down -v   # stop and delete all data
```

## Running a service locally

Run each service with the `dev` profile (the IntelliJ run configurations in `.run/` already do this).
It adds demo data and SQL logging. From a terminal:

```shell
java -jar catalog-service/target/catalog-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev
```

## Build

```shell
./mvnw verify        # Git Bash, Linux, macOS
mvnw.cmd verify      # Windows Command Prompt / PowerShell
```

The tests start their own PostgreSQL in Docker (Testcontainers), so Docker must be running.
They never touch the database from `docker/compose.yml`.
