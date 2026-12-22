# Proposal

## Why

The online portal and guest-house counters sell the same nightly inventory. Concurrent P1 bookings can read the same available count and commit more rooms than the property has, including when requests reach different application instances.

## What Changes

- Enforce room capacity in the shared database for each guest house, room type, and stay date. A booking reserves its full requested quantity and commits together with its availability decrement.
- Preserve the booking and availability API contracts. Insufficient capacity returns `409 INSUFFICIENT_CAPACITY`. Database lock timeouts and infrastructure errors remain server errors in the existing JSON format.
- Verify the P2 acceptance case with 50 simultaneous one-room requests against ten rooms. Exactly ten return `201`, forty return `409 INSUFFICIENT_CAPACITY`, and the database has zero available rooms and exactly ten rooms booked, with no server errors. Repeat the case across two independent application JVMs sharing one H2 database.
- Keep P2 scoped to concurrent booking creation. Idempotency, cancellation, receipt generation, and unrelated P1 changes are out of scope.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `room-booking` gains a concurrent booking requirement that extends the nightly availability and atomicity guarantees defined in the completed P1 `add-room-booking` change.

## Impact

- Affects the booking service, nightly inventory repository and write path, and focused integration tests. The existing entities, tables, constraints, REST routes, and DTOs support the change.
- Preserves Java 21, Spring Boot 3.x, Spring Data JPA, Hibernate, H2, Maven, and JUnit 5. Shared-instance tests use H2 TCP with an isolated in-memory database. Normal local startup still uses embedded, file-backed H2.
