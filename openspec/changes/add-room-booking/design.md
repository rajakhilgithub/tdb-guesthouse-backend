# Design

## Context

See [proposal.md](proposal.md) for motivation. The current application is a Java 21 / Spring Boot 3 application with JPA, Hibernate, H2, Bean Validation, and a single context-load test; it has no existing booking model or API. This change uses the existing module and adds one package-by-feature area.

## Goals / Non-Goals

**Goals:**

- Manage multiple guest houses, each with its own room-type catalog and date-specific inventory.
- Provide the P1 create, book, and lookup operations with clear validation and one error response shape.
- Keep each booking and its capacity check in one transaction, with database constraints protecting row-level invariants.
- Keep the implementation and tests within the existing stack.

**Non-Goals:**

- Preventing oversubscription from simultaneous booking requests; that is P2.
- Idempotency keys, booking cancellation/status transitions, or receipt generation.
- Authentication/authorization, payment processing, guest-house address/contact management, or adding infrastructure.

## Decisions

### Domain and persistence

- Model `GuestHouse` as an entity with a UUID identifier and nonblank name. Guest-house names are not globally unique; the identifier distinguishes houses that share a display name.
- Model `RoomType` as a catalog entity with an identifier, a guest-house foreign key, and display name. Store a trimmed, case-normalized name and enforce uniqueness on `(guest_house_id, normalized_name)` so names differing only by case cannot duplicate a type within one house while the same type name can be used by another house.
- Model `NightlyRoomInventory` separately, referencing one room type and containing the stay date, local check-in time, total room capacity, and available room count. Initialize available count to total capacity. Enforce uniqueness on `(room_type_id, stay_date)`, positive total capacity, and `0 <= available_rooms <= total_rooms` with database constraints.
- Model `Booking` as an immutable P1 reservation with a UUID identifier, a foreign key to nightly inventory, a positive room count, devotee name, and phone number. Add a database check for positive room count.
- Treat the inventory's available room count as persisted state. Every successful booking decrements it by the booking room count in the same transaction that persists the booking.

### REST API and DTOs

Use JSON request/response records and guest-house-scoped resource operations:

| Operation | Endpoint | Result |
| --- | --- | --- |
| Create a guest house | `POST /api/v1/guest-houses` with `name` | `201` and guest-house identifier/name |
| Create a room type | `POST /api/v1/guest-houses/{guestHouseId}/room-types` with `name` | `201` and guest-house and room-type identifiers/names |
| Add nightly inventory | `POST /api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights` with `stayDate`, `checkInTime`, and `totalRooms` | `201` and inventory including initial `remainingRooms` |
| Create a booking | `POST /api/v1/guest-houses/{guestHouseId}/bookings` with `roomTypeId`, `stayDate`, `roomCount`, `devoteeName`, and `devoteePhone` | `201` and booking details/identifier |
| Retrieve a booking | `GET /api/v1/bookings/{bookingId}` | `200` with booking and guest-house details or `404` |
| Retrieve nightly inventory | `GET /api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights/{stayDate}` | `200` with check-in time, total rooms, and remaining rooms or `404` |

Repeated guest-house creation allows multiple properties; repeated nested room-type creation allows multiple types per property. Use UUIDs serialized as JSON strings. Reject a nested request when the room type does not belong to the guest house in its path. Accept ISO-8601 calendar dates and local times. Check-in time is a guest-house local time in `Asia/Kolkata`, not a timestamp or a per-booking override.

### Booking transaction and capacity behavior

The booking service loads the selected guest house's room type and nightly inventory, checks the stored available count, rejects requests larger than that count, decrements availability, and inserts the booking in one transaction. A missing guest house, mismatched room type, or missing inventory is `404`; insufficient capacity is `409`. The booking insert and decrement must both commit or both roll back. A rejected or failed booking must leave both the booking rows and availability unchanged.

This P1 read-check-decrement flow is not safe against two concurrent transactions reading the same available count. Do not add pessimistic/optimistic locking, atomic conditional decrement, serializable isolation, or retry logic in this change. P2 will select and specify the database-level concurrency mechanism. Row-level unique, foreign-key, and value-range constraints still apply in P1.

### Validation and error handling

- Use Bean Validation on request records and enforce the corresponding invariants again with database constraints where applicable.
- Require nonblank guest-house, room-type, and devotee names, a nonblank phone string, and positive capacity and room count. Keep phone numbers as strings to preserve leading zeroes; do not impose a country-specific phone-number pattern.
- Return all API errors through centralized exception handling in one JSON shape: `timestamp`, `status`, `code`, `message`, `path`, and `fieldErrors` (an empty list when there are no field errors). Use `400` for malformed/invalid requests, `404` for missing resources, `409` for duplicate catalog/inventory entries or insufficient capacity, and a generic `500` response for unexpected failures. Do not include stack traces or personal information in error messages or logs.
- Use `Asia/Kolkata` for business time and an injected `Clock` for generated error timestamps; no rule rejecting past stay dates is introduced.

### Tests

Use the existing Spring Boot Test, JUnit 5, and Mockito dependencies. Cover persistence/API success paths, initial availability equaling total capacity, the eight-room/two-room decrement, over-capacity and failed-booking rollback, both lookup outcomes, duplicate and availability-range constraints, malformed and boundary inputs, and the shared JSON error shape. Use the existing separate in-memory H2 test configuration; do not use local file-backed development data in tests.

## Assumptions and Trade-offs

- Guest houses are created first, room types are created under a guest house, and nightly inventory is added to a room type in a separate request. This hierarchy lets each property independently use types such as Standard and Deluxe.
- Guest-house names need not be globally unique; UUIDs distinguish properties. Room-type names are unique within each guest house but may be reused by another guest house.
- The requested room count during inventory setup represents total physical capacity for that room type and date, and initial availability equals this capacity. P1 has no separate manual availability adjustment operation. Any future cancellation behavior must restore available rooms in the same transaction as the cancellation state change.
- A room-type name is unique after trimming and case normalization. This provides a single stable catalog identity while retaining a display name.
- Names are bounded to 100 characters and phone strings to 32 characters; phone syntax is otherwise accepted as supplied. These limits prevent unbounded input without assuming one national numbering format.
- Past stay dates are not prohibited because no booking-window policy was specified. Dates and check-in times use local guest-house values; no overnight/time-zone conversion rules are added.
- P1 bookings have no lifecycle state because cancellation is out of scope. Every persisted booking counts against nightly capacity.
- Persisting availability avoids summing bookings on each lookup but introduces a value that must be updated consistently with each booking. Transactional booking writes and database range constraints keep sequential P1 operations consistent; P2 must address concurrent updates.

## Risks / Trade-offs

- **Concurrent requests can overbook or lose an availability decrement in P1** → Explicitly limit the guarantee to sequential booking operations and implement database-level protection in P2; do not claim P1 prevents races.
- **Persisted availability can drift if a write path fails to update it** → Keep booking creation and decrement in one transaction, enforce the availability range in the database, and require future booking lifecycle operations to update availability transactionally.
- **Case-insensitive uniqueness depends on normalization** → Normalize consistently before persistence and enforce uniqueness on the normalized column in the database.
- **Devotee contact details are personal information** → Return them only in the requested booking response, avoid logging them, and use synthetic values in tests.

## Migration Plan

Create the guest-house, room-type, nightly-inventory, and booking tables and constraints through the existing Hibernate/H2 schema management for this assessment. No separate migration service or dependency is introduced. Before rolling back against a database containing bookings, back up the local database; removing the feature must not silently delete booking data.
