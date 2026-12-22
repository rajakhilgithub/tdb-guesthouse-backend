# Tasks

## 1. Persistence model and constraints

- [x] 1.1 Add guest-house, room-type, nightly-inventory, and booking persistence models with identifiers and relationships; verify entity mapping with focused JPA tests.
- [x] 1.2 Enforce normalized room-type-name uniqueness per guest house, unique room-type/stay-date inventory, foreign keys, and positive capacity/booking counts; verify valid inserts and rejected constraint violations against in-memory H2.
- [x] 1.3 Add repository operations for inventory lookup and booking persistence; verify nightly inventory and booking data through focused JPA tests.

## 2. Guest-house, room-type, and nightly inventory API

- [x] 2.1 Add validated request/response record DTOs and guest-house creation; verify multiple guest houses receive distinct identifiers with API tests.
- [x] 2.2 Add room-type creation nested under a guest house; verify multiple types per house, same-name types across different houses, duplicate rejection within one house, and missing-house errors with API tests.
- [x] 2.3 Add nightly-inventory creation nested under a guest house and room type; verify successful responses, ownership checks, duplicate rejection, and initial remaining capacity with API tests.
- [x] 2.4 Add centralized JSON error handling and validation for required fields, name/phone length limits, positive counts, and invalid date/time input; verify the common error structure and field details with API tests.

## 3. Booking creation and retrieval

- [x] 3.1 Implement transactional sequential capacity checks and booking persistence without adding P2 concurrency controls; verify that booking two of eight rooms leaves six and that an over-capacity request persists no booking.
- [x] 3.2 Add guest-house-scoped booking creation with validated DTOs and UUID identifiers; verify successful multi-room bookings, mismatched house/type rejection, missing nightly inventory, and invalid devotee details through API tests.
- [x] 3.3 Add booking lookup by identifier; verify returned booking details and the common not-found response for an unknown identifier.

## 4. Nightly availability and integration verification

- [x] 4.1 Add guest-house-scoped nightly inventory lookup with remaining availability; verify the returned property/type/date, check-in time, total capacity, remaining count, and not-found behavior.
- [x] 4.2 Run the complete Maven test suite from `tdb-backend/` with `./mvnw test`; verify all existing and new tests pass using the separate in-memory H2 database.

## 5. Persist nightly availability

- [x] 5.1 Add `availableRooms` to nightly inventory, initialize it to total capacity, and enforce the database range `0 <= available_rooms <= total_rooms`; verify entity mapping and constraints.
- [x] 5.2 Check and decrement available rooms in the same transaction that persists a successful booking, without adding P2 concurrency controls; verify over-capacity and failed bookings leave availability unchanged.
- [x] 5.3 Return the stored available count from inventory creation, lookup, and booking-capacity checks; remove obsolete aggregate-count logic where it is no longer needed.
- [x] 5.4 Add focused tests for initial availability, sequential decrement, rollback, and range constraints; update directly related documentation and run `./mvnw clean verify` from `tdb-backend/`.
