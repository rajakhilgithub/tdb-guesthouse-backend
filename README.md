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
Create a guest house and room type first, then use their IDs and an inventory
date that exists.

Guest-house codes are assigned by the server and remain stable. They use the
format `GH` followed by eight digits (for example, `GH00000001`); they are
identifiers, not operator-supplied abbreviations.

```sh
curl -i -X POST http://localhost:8080/api/v1/guest-houses \
  -H 'Content-Type: application/json' \
  -d '{"name":"Temple Guest House"}'
```

The response contains the generated code:

```json
{"id":"00000000-0000-0000-0000-000000000001","name":"Temple Guest House","code":"GH00000001"}
```

```sh
curl -i -X POST http://localhost:8080/api/v1/guest-houses/00000000-0000-0000-0000-000000000001/bookings \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 743fc061-d663-4a6f-abdb-812ebd9c4c62' \
  -d '{"roomTypeId":"00000000-0000-0000-0000-000000000002","stayDate":"2027-03-10","roomCount":2,"devoteeName":"Test Devotee","devoteePhone":"0123456789"}'
```

Every successful booking has one immutable receipt number. Its format is
`{GUESTHOUSE_CODE}/{FINANCIAL_YEAR}/{SEQUENCE}`, for example
`GH00000001/2026-27/000001`. Financial years run from 1 April through 31 March,
and are selected from the booking creation timestamp in `Asia/Kolkata`, not
from the stay date. Each guest house has an independent sequence per financial
year, starting at `000001`.

The booking response includes `guestHouseCode` and `receiptNumber`:

```json
{
  "bookingId":"00000000-0000-0000-0000-000000000003",
  "guestHouseId":"00000000-0000-0000-0000-000000000001",
  "guestHouseName":"Temple Guest House",
  "guestHouseCode":"GH00000001",
  "roomTypeId":"00000000-0000-0000-0000-000000000002",
  "roomTypeName":"Standard",
  "stayDate":"2027-03-10",
  "checkInTime":"14:00:00",
  "roomCount":2,
  "devoteeName":"Test Devotee",
  "devoteePhone":"0123456789",
  "receiptNumber":"GH00000001/2026-27/000001"
}
```

- `201 Created` returns the booking. A retry of that successful request returns the same status, body, booking ID, and receipt number, even if inventory has sold out.
- `400 VALIDATION_ERROR` includes a field error for a missing or invalid key. Keys are case-sensitive and accept 1 to 128 ASCII letters, digits, `.`, `_`, `~`, or `-`.
- `409 IDEMPOTENCY_CONFLICT` means a successful booking already used the key with different details. `409 INSUFFICIENT_CAPACITY` still applies to new booking attempts when rooms are unavailable.
- `409 RECEIPT_SEQUENCE_EXHAUSTED` means the six-digit sequence has reached `999999` for that guest house and financial year. It does not wrap or reuse a receipt number.
- `503 IDEMPOTENCY_RETRY_LATER` means the key claim timed out. Retry with backoff using the same key and details.
- Receipt allocation, inventory reservation, booking persistence, and idempotency response storage share one transaction. Rejected or rolled-back bookings do not consume receipt numbers.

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

### Upgrade an existing H2 database

For P4, pause booking traffic and apply
[`booking-cancellation-h2.sql`](tdb-backend/src/main/resources/db/booking-cancellation-h2.sql)
once to the existing database using H2's SQL tooling before deploying P4.
The repeatable script defaults existing bookings to `CONFIRMED` with a null
cancellation timestamp and installs the state constraint. It preserves
booking IDs, availability, and stored creation responses. In shared H2 mode,
apply it against the common database and start the application instances with
`ddl-auto=validate`. Hibernate creates the schema for fresh databases.

For P5, stop all application instances and booking writers and take a database
backup before starting the upgraded application. Its H2 schema initializer
runs before Hibernate. It assigns codes to existing guest houses in UUID order,
preserving their IDs and names. If the schema has not yet been upgraded and any
booking or idempotency row exists, startup fails before changing the schema or
data; the project deliberately does not invent historical receipt numbers or
creation timestamps. Once the P5 schema is present, later application starts
are safe with existing bookings. For shared H2, start one instance with
`ddl-auto=update` to perform the upgrade, then start the remaining instances
with `ddl-auto=validate`.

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

## Assessment Pull Requests

| Problem | Description | Pull Request |
|---------|-------------|--------------|
| P1 | Room Booking API | [PR 1](https://github.com/rajakhilgithub/tdb-guesthouse-backend/pull/1) |
| P2 | Prevent Double Booking | [PR 2](https://github.com/rajakhilgithub/tdb-guesthouse-backend/pull/2) |
| P3 | Idempotent Booking and Safe Retries | [PR 3](https://github.com/rajakhilgithub/tdb-guesthouse-backend/pull/3) |
| P4 | Booking Cancellation | [PR 4](https://github.com/rajakhilgithub/tdb-guesthouse-backend/pull/4) |
| P5 | Sequential Receipt Generation | [PR 5](https://github.com/rajakhilgithub/tdb-guesthouse-backend/pull/5) |
