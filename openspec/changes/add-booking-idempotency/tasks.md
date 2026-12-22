# Tasks

Implement the [room-booking specification delta](specs/room-booking/spec.md) using the persistence and transaction design in [design.md](design.md).

## 1. Booking API and request identity

- [ ] 1.1 Require and validate exactly one `Idempotency-Key` header in `BookingController` and use `ApiExceptionHandler` for header errors. Add API tests for missing, blank, overlength, invalid-character, and repeated headers with `400 VALIDATION_ERROR`, the header field error, and no state changes. Update valid booking requests in existing test fixtures to supply a new key for each independent booking.
- [ ] 1.2 Fingerprint the fixed-order normalized fields with standard Java SHA-256. Pin a serialization fixture and verify equivalent parsed requests produce the same fingerprint while quantity, path guest house, room type, date, name, and phone changes independently change it.
- [ ] 1.3 Document the breaking header requirement in the booking API examples, including a UUID example, how to reuse it on retry, and the expected `201`, `409`, and `503` responses. Verify the example values against the header validation rules and the normalized booking request contract.

## 2. Atomic booking and stored replay

- [ ] 2.1 Map `booking_idempotency` under existing Hibernate schema management with the key primary key, booking foreign key, creation time, request fingerprint, and successful response fields. Verify the H2 schema and constraints, including key case sensitivity and the completed record shape.
- [ ] 2.2 Implement the insert-first claim and transactional booking attempt using the existing P2 guarded reservation on the same datasource and transaction. Persist the status and JSON body before commit. In real H2 API tests, force an unrelated booking unique-constraint violation after the decrement and a snapshot-persistence failure after the booking insert. Verify rollback of the claim, booking, and inventory write, the existing error responses, and successful same-key retries after removing each failure.
- [ ] 2.3 Translate only the claim's unique-key violation into the internal duplicate signal. Read the committed result in a fresh transaction through the Spring proxy. Verify two one-room requests with the same key and ten initial rooms return identical `201` bodies and booking IDs, with one booking row, one completed key row, one booked room, and nine available rooms. Verify replay with equivalent JSON formatting and normalized names/phones, and replay after the original response is discarded and inventory reaches zero.
- [ ] 2.4 Verify `409 IDEMPOTENCY_CONFLICT` for a committed key reused with a different quantity or other booking details, including a different path guest house. Verify different keys with identical details return different IDs and both consume capacity when rooms suffice. Assert HTTP responses, stored original snapshots, and booking, key, and availability state.
- [ ] 2.5 Preserve the existing JSON errors for business rejections and post-claim database errors. Verify missing inventory and insufficient capacity leave no key, the same-key request for missing inventory succeeds once that inventory is created, and a P2 inventory lock timeout stays `500 INTERNAL_ERROR`. Force a claim lock timeout with a separate H2 transaction and a short test lock wait, then verify `503 IDEMPOTENCY_RETRY_LATER` and same-key success after the lock holder rolls back.

## 3. Concurrency and regression verification

- [ ] 3.1 Reuse the P2 request synchronizer with committed H2 fixtures, real transactions, bounded waits, and executor cleanup. Verify 50 simultaneous one-room requests with one key all return the same `201` body and booking ID, with one completed key, one booking, and nine rooms remaining. Also race two different quantities with one key and verify one `201`, one `409 IDEMPOTENCY_CONFLICT`, and one deduction for the winning quantity.
- [ ] 3.2 Extend the P2 shared H2 TCP fixture with duplicates sent to both independent application JVMs. Verify both return the same `201` body and ID and read the same remaining capacity, and the shared database contains one completed key and one booked room. Keep independent JVM startup, request, and teardown timeouts.
- [ ] 3.3 Preserve the P2 single- and multi-instance 50-request cases with 50 distinct keys. Verify ten `201` responses, forty `409 INSUFFICIENT_CAPACITY` responses, zero server errors, zero remaining rooms, ten committed one-room bookings, and ten completed idempotency records in each case. Keep the P1 booking and availability checks and the P2 last-room, mixed-quantity, separate-inventory, rollback, and error coverage.
- [ ] 3.4 Run the focused P3 tests and `./mvnw clean verify` from `tdb-backend/`. Confirm P1 and P2 regression tests pass and report the observed status counts and database state from the same-key and distinct-key concurrent runs.

## Workflow follow-up

- Archive the completed P1 and P2 changes before archiving P3, so the P1 `room-booking` requirements are present in the main spec when the P3 delta is applied.
