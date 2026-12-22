# TDB Guest-house Booking Backend

A Java 21 and Spring Boot 3 application for a temple board guest-house room
booking service. The Maven project is in [`tdb-backend/`](tdb-backend/).

## Prerequisites

- JDK 21
- Maven (or use the included Maven Wrapper)

## Build

From the repository root:

```sh
cd tdb-backend
./mvnw clean verify
```

On Windows, use `mvnw.cmd clean verify`.

## Run locally

From `tdb-backend/`:

```sh
./mvnw spring-boot:run
```

The local profile uses a file-backed H2 database under `tdb-backend/data/` and
exposes the H2 console at `http://localhost:8080/h2-console`.

## Run multiple instances with shared H2

Run one H2 TCP server that owns the database. Give every application instance
the same TCP JDBC URL and database credentials, and assign each instance a
different HTTP port. Initialize the schema once using `ddl-auto=update` on one
instance before opening booking traffic. Use `ddl-auto=validate` on each instance
after initialization.

For example, with the database already created under the H2 server account's
home directory, run from `tdb-backend/`:

```sh
SPRING_DATASOURCE_URL='jdbc:h2:tcp://127.0.0.1:9092/~/tdb-guesthouse' \
SPRING_JPA_HIBERNATE_DDL_AUTO=validate \
SERVER_PORT=8081 \
./mvnw spring-boot:run
```

The default embedded URL is for single-instance development. Booking writes
use a 10-second H2 lock wait per connection, configurable through
`spring.datasource.hikari.connection-init-sql`.

## Test

From `tdb-backend/`:

```sh
./mvnw test
```

Tests use a separate in-memory H2 database; they do not use or modify local
development database files. The multi-instance booking test starts its own H2
TCP server and two application JVMs on ephemeral ports and uses one isolated
in-memory database.

## OpenSpec

OpenSpec configuration and specifications are under [`openspec/`](openspec/).
The planned work is split into five independent changes: room booking API,
concurrent double-booking prevention, idempotent retries, booking cancellation,
and financial-year sequential receipt generation.
