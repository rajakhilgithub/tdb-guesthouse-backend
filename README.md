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

## Create a booking and retry safely

Booking creation requires one `Idempotency-Key` header. Generate and save a
unique key for each new booking before the first request. If the response is
lost or a transient error occurs, reuse the same key and booking details.
Use your guest house ID, room type ID, and an inventory date that exists.

```sh
curl -i -X POST http://localhost:8080/api/v1/guest-houses/00000000-0000-0000-0000-000000000001/bookings \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 743fc061-d663-4a6f-abdb-812ebd9c4c62' \
  -d '{"roomTypeId":"00000000-0000-0000-0000-000000000002","stayDate":"2027-03-10","roomCount":2,"devoteeName":"Test Devotee","devoteePhone":"0123456789"}'
```

- `201 Created` returns the booking. A retry of that successful request returns the same status, body, and booking ID, even if inventory has sold out.
- `400 VALIDATION_ERROR` includes a field error for a missing or invalid key. Keys are case-sensitive and accept 1 to 128 ASCII letters, digits, `.`, `_`, `~`, or `-`.
- `409 IDEMPOTENCY_CONFLICT` means a successful booking already used the key with different details. `409 INSUFFICIENT_CAPACITY` still applies to new booking attempts when rooms are unavailable.
- `503 IDEMPOTENCY_RETRY_LATER` means the key claim timed out. Retry with backoff using the same key and details.

## Cancel a booking

Use the booking ID from the creation response to cancel the entire booking.
The cancellation endpoint takes no request body or idempotency key.

```sh
curl -i -X POST http://localhost:8080/api/v1/bookings/00000000-0000-0000-0000-000000000003/cancel
```

- `200 OK` returns the existing booking details with `status` set to `CANCELLED` and an ISO timestamp in `cancelledAt`. The original room count becomes available again on the same night.
- Repeating a cancellation, even after check-in, returns `200` with the first cancellation timestamp and restores no additional rooms.
- A confirmed booking can be cancelled strictly before its scheduled check-in in `Asia/Kolkata`. At or after check-in, the API returns `409 CANCELLATION_WINDOW_CLOSED`.
- An unknown ID returns `404 BOOKING_NOT_FOUND`. A malformed ID returns `400 MALFORMED_REQUEST`.

`GET /api/v1/bookings/{bookingId}` returns the current `status` and
`cancelledAt`. For a confirmed booking, `cancelledAt` is `null`. Retrying the
original creation request with its key still returns the original `201`
response, even after cancellation.

### Upgrade an existing H2 database for cancellation

Pause booking traffic and apply
[`booking-cancellation-h2.sql`](tdb-backend/src/main/resources/db/booking-cancellation-h2.sql)
once to the existing database using H2's SQL tooling before deploying P4.
The repeatable script defaults existing bookings to `CONFIRMED` with a null
cancellation timestamp and installs the state constraint. It preserves
booking IDs, availability, and stored creation responses. In shared H2 mode,
apply it against the common database and start the application instances with
`ddl-auto=validate`. Hibernate creates the schema for fresh databases.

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
