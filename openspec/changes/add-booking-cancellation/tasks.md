# Tasks

Implement the [room-booking specification delta](specs/room-booking/spec.md) using the transaction and migration plan in [design.md](design.md).

## 1. Booking state and retrieval

- [x] 1.1 Add `CONFIRMED` and `CANCELLED` booking states and the nullable cancellation instant to `room_bookings`. Keep the positive quantity and existing foreign key constraints, and test that H2 rejects invalid status and timestamp combinations.
- [x] 1.2 Document and verify the repeatable H2 schema upgrade for a populated P3 database. Verify an existing booking is readable as `CONFIRMED` with null `cancelledAt`, its inventory remains unchanged, and any linked creation snapshot is preserved. Verify the upgraded schema works with `ddl-auto=validate`.
- [x] 1.3 Add the current-state response for booking retrieval and cancellation. Verify retrieval retains the existing response fields and shows a new or pre-P4 booking as `CONFIRMED` with null `cancelledAt`. Keep the existing creation response record for P3 replay.

## 2. Cancellation, cutoff, and atomic inventory restoration

- [x] 2.1 Add the booking-row pessimistic write lookup and guarded inventory increment. Verify against H2 that the increment changes exactly the target inventory by the booked quantity and that the headroom guard leaves availability unchanged when the increase would exceed total capacity.
- [x] 2.2 Implement `POST /api/v1/bookings/{bookingId}/cancel` with one transaction covering the post-lock cutoff decision, inventory restoration, and status and timestamp persistence. Verify cancellation of a two-room booking on a sold-out night returns `200`, preserves the booking row and original quantity, restores exactly two rooms only to the selected inventory, and makes the booking retrievable as `CANCELLED`.
- [x] 2.3 Verify with a controllable clock that cancellation immediately before check-in succeeds and cancellation at or after check-in returns `409 CANCELLATION_WINDOW_CLOSED` with unchanged state. Verify malformed and unknown IDs return `400 MALFORMED_REQUEST` and `404 BOOKING_NOT_FOUND` in the existing JSON format.
- [x] 2.4 Verify repeated cancellation before, at, and after check-in returns `200` with the original timestamp and restores rooms only once. Document the endpoint, cutoff, retry behavior, and live retrieval fields with an HTTP example.
- [x] 2.5 Use test-only H2 constraints to force inventory restoration to fail and booking persistence to fail after restoration. Verify both requests return the common JSON error response and preserve the confirmed state, null timestamp, and original availability. Remove the failures and verify the booking can still be cancelled.

## 3. Concurrency and creation replay

- [x] 3.1 Exercise simultaneous cancellation of one booking with committed H2 fixtures and the existing request synchronizer. Repeat across the two-JVM H2 TCP fixture using the same test time. Verify all successful responses have the same cancelled booking and timestamp, and the database reflects only one restoration. Bound startup, lock waits, request completion, and teardown.
- [x] 3.2 Hold a booking lock in a separate database transaction and let a cancellation wait while the test clock reaches check-in. Release the lock and verify `409 CANCELLATION_WINDOW_CLOSED` with unchanged state. Use a bounded observation of the blocked session to coordinate the test.
- [x] 3.3 Race a one-room booking using a fresh creation key against cancellation of an existing two-room booking on a five-room night. Verify both operations succeed, the original booking remains cancelled, one new confirmed room is booked, and four rooms remain in the database and availability API.
- [x] 3.4 Retry the original P3 creation POST after cancellation using the same key and payload. Verify the original `201` body and booking ID, one historical booking row and the original idempotency record, no additional deduction, and a GET response that still reports `CANCELLED` with the first cancellation timestamp.

## 4. Regression verification

- [x] 4.1 Run focused cancellation tests and `./mvnw clean verify` from `tdb-backend/`. Verify P1 creation and retrieval, the P2 50-distinct-request capacity case, and P3 sequential and 50-same-key replay cases still pass. Report the outcomes of the sold-out cancellation, cutoff, and concurrent restoration tests.

## Workflow follow-up

- Sync the completed P3 requirements into the main `room-booking` spec before archiving P4 on this branch.
