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

## Test

From `tdb-backend/`:

```sh
./mvnw test
```

Tests use a separate in-memory H2 database; they do not use or modify local
development database files.

## OpenSpec

OpenSpec configuration and specifications are under [`openspec/`](openspec/).
The planned work is split into five independent changes: room booking API,
concurrent double-booking prevention, idempotent retries, booking cancellation,
and financial-year sequential receipt generation. No booking features are
implemented in this initial setup.
