# Tasks

Implement the [room-booking specification delta](specs/room-booking/spec.md) using the transaction and H2 test design in [design.md](design.md).

## 1. Atomic reservation and error handling

- [ ] 1.1 Add the scoped inventory UUID lookup and conditional decrement in `NightlyRoomInventoryRepository`. Verify against H2 that an exact-fit reservation affects one row and that an excess request affects zero rows without changing inventory.
- [ ] 1.2 Use the conditional update and booking insert in `BookingService.create`'s existing transaction. Flush and clear around the bulk update, load the booking's inventory afterward, and remove the old entity decrement. Verify sequential booking and lookup, the existing `409 INSUFFICIENT_CAPACITY`, and missing or mismatched inventory through the P1 API tests.
- [ ] 1.3 Add an HTTP rollback test with a real booking insert failure after the decrement. Verify the existing JSON error envelope, unchanged availability and booking rows after failure, and successful reuse of the rooms after removing the test constraint.
- [ ] 1.4 Configure the bounded H2 lock wait and preserve the distinction between the zero-row capacity result and database exceptions. Verify with a separate transaction holding the target row that the HTTP request returns `500 INTERNAL_ERROR` with the common envelope and leaves inventory and bookings unchanged.

## 2. Concurrent booking in one application instance

- [ ] 2.1 Add a Spring Boot integration test that submits 50 simultaneous one-room HTTP requests against ten rooms. Use committed in-memory H2 fixtures, a bounded executor with ready and start latches, bounded request and completion timeouts, and teardown that releases workers on failures. Assert ten `201` responses, forty `409 INSUFFICIENT_CAPACITY` responses, no server errors, zero availability in the API and database, and exactly ten booked rooms across the ten rows matching successful responses.
- [ ] 2.2 Cover two requests competing for the last room and concurrent two-, three-, and four-room requests against five rooms. Verify HTTP results, full requested quantities for successful bookings, remaining availability, and persisted rows and sums without assuming an order of winners.
- [ ] 2.3 Exercise concurrent requests against different nights of one room type and a different room type on the same night. Verify each inventory's responses, remaining rooms, and committed bookings independently.

## 3. Shared database across application JVMs

- [ ] 3.1 Start a test-local H2 TCP server serving the isolated named in-memory database and launch two independent application JVMs pointing to it. Verify that an inventory seeded once is readable over HTTP from both processes, with independent connection pools and one schema initializer. Bound startup and shutdown, and release both child processes, the server, and test connections even when startup or assertions fail.
- [ ] 3.2 Split the synchronized 50-request acceptance case evenly between the two HTTP ports. Verify the combined ten successes and forty capacity conflicts with no server errors, zero remaining rooms through both APIs, and ten one-room booking rows matching the successful responses in the shared database.
- [ ] 3.3 Document the JDBC override and single schema initialization for shared H2. Verify the documented shared settings against the integration fixture and verify default single-instance startup still selects embedded H2 without a TCP server.

## 4. Regression verification

- [ ] 4.1 Run the focused P2 integration tests and `./mvnw clean verify` from `tdb-backend/`. Verify the P1 API and entity-mapping suites pass with isolated in-memory H2 and report the aggregate outcomes of both 50-request cases.
