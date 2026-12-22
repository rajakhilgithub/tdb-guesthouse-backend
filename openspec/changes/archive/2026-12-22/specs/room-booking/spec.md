# Spec Delta

## MODIFIED Requirements

### Requirement: Book rooms for a devotee

The system SHALL allow a devotee booking to reserve a positive number of rooms for one room type and stay date under the selected guest house, with the devotee's name and phone number. Booking creation SHALL require a valid `Idempotency-Key` header.

#### Scenario: Booking is created within capacity
- **WHEN** a valid booking with an unused idempotency key is submitted for a room type belonging to the selected guest house and its nightly inventory has enough remaining rooms
- **THEN** the system creates the booking, assigns it a unique identifier, and returns `201 Created` with the booking details

#### Scenario: Booking without nightly inventory is rejected
- **WHEN** a new booking is submitted for a room type and stay date under the selected guest house with no nightly inventory
- **THEN** the system returns a not-found error and creates no booking

#### Scenario: Booking cannot use a room type from another guest house
- **WHEN** a new booking uses a room type that does not belong to the guest house in the request
- **THEN** the system returns a not-found error and creates no booking

### Requirement: Keep nightly remaining availability accurate

The system SHALL store the available room count for each nightly inventory, initialize it to the total room capacity, and report this stored count scoped to the guest house, room type, and stay date. It SHALL decrement available rooms in the same transaction that creates a booking and reject a new booking above available capacity without creating a booking or changing availability. A replayed success SHALL leave availability unchanged.

#### Scenario: Remaining rooms reflect a successful booking
- **WHEN** nightly inventory has eight rooms and a devotee books two rooms using a new key
- **THEN** the system persists the booking, decrements available rooms from eight to six, and reports six available rooms for that room type and stay date

#### Scenario: Booking exceeding remaining capacity is rejected
- **WHEN** a new booking requests more rooms than remain for the selected room type and stay date
- **THEN** the system returns a conflict error, leaves existing bookings and available rooms unchanged, and does not create the rejected booking

#### Scenario: Booking failure rolls back the availability decrement
- **WHEN** a booking cannot be committed after its availability decrement has been attempted
- **THEN** the system rolls back both the decrement and booking persistence

## ADDED Requirements

### Requirement: Validate the booking idempotency key

Booking creation SHALL accept exactly one `Idempotency-Key` value of 1 to 128 ASCII characters from `A-Z`, `a-z`, `0-9`, `-`, `_`, `.`, and `~`. The system SHALL compare key values case-sensitively in a single namespace for booking creation across guest houses. Clients SHALL use a fresh key for each new logical booking and reuse that key on retry.

#### Scenario: Missing or invalid header is rejected
- **WHEN** an otherwise valid booking request has no key, a blank key, multiple key values, or a key containing disallowed characters or more than 128 characters
- **THEN** the system returns `400 VALIDATION_ERROR` in the common JSON format with a field error for `Idempotency-Key`
- **AND** the request creates no booking, consumes no inventory, and stores no key

### Requirement: Replay a successful booking for the same request

For a committed booking, the system SHALL retain its idempotency key, request identity, and original successful HTTP status and JSON body. A valid request with the same key and the same normalized booking fields SHALL return that stored result without checking or reserving current inventory.

#### Scenario: The same request is sent twice
- **GIVEN** nightly inventory has ten available rooms and no bookings
- **WHEN** the client sends the same one-room booking twice with the same key
- **THEN** both responses are `201 Created` with the same booking ID and response body
- **AND** exactly one booking for one room and one completed idempotency record exist, with nine available rooms remaining

#### Scenario: A retry arrives after the original response is lost and inventory sells out
- **GIVEN** the original booking committed, the client lost its response, and no rooms remain
- **WHEN** the client resends the original request with the same key
- **THEN** the system returns the original `201` status, JSON body, and booking ID without creating another booking or modifying inventory

#### Scenario: Equivalent requests have the same identity
- **GIVEN** a request committed with a particular key
- **WHEN** a valid retry reorders JSON properties, changes JSON formatting, or adds leading or trailing whitespace to the devotee name or phone number that is removed by booking creation
- **THEN** the system returns the original successful response without adding committed records or changing inventory

### Requirement: Reject conflicting reuse of a successful booking key

The system SHALL return `409 IDEMPOTENCY_CONFLICT` in the common JSON format when a valid request uses a committed key with different normalized booking fields. Request identity includes guest house, room type, stay date, room count, and the normalized devotee name and phone number.

#### Scenario: A committed key is reused with a different quantity
- **WHEN** a client resends a committed key with a different positive room count
- **THEN** the system returns `409 IDEMPOTENCY_CONFLICT` and preserves the original booking, available rooms, and replay result

#### Scenario: A committed key is reused with other changed booking details
- **WHEN** a client resends a committed key with a different valid guest house, room type, stay date, devotee name, or phone number
- **THEN** the system returns `409 IDEMPOTENCY_CONFLICT` without returning the stored booking details or changing either inventory

#### Scenario: Identical booking details use different keys
- **WHEN** two valid requests with identical booking details use different keys and capacity is sufficient for both
- **THEN** the system creates two bookings with distinct identifiers, stores two completed idempotency records, and deducts both quantities

### Requirement: Make concurrent booking retries atomic

The system SHALL claim a key before reserving capacity and commit the claim, inventory decrement, booking, and replay result in one database transaction. This guarantee SHALL apply when requests reach different application instances connected to the same database.

#### Scenario: Fifty requests share one booking key
- **GIVEN** ten rooms are available for a nightly inventory with no bookings
- **WHEN** 50 valid simultaneous one-room requests share the same key and normalized details against a healthy database
- **THEN** all 50 return the same `201` response and booking ID, exactly one booking and one completed idempotency record are committed, and nine rooms remain

#### Scenario: Independent application instances receive duplicate requests
- **GIVEN** two application instances in separate JVMs share the same database and its nightly inventory has ten available rooms
- **WHEN** the same valid one-room request and key are submitted simultaneously to both instances against a healthy database
- **THEN** both return the same `201` response and booking ID, exactly one booking and one completed idempotency record are committed, and nine rooms remain

#### Scenario: Concurrent requests share a key but request different quantities
- **GIVEN** there are enough rooms to satisfy either request individually and no booking has committed for the key
- **WHEN** two valid requests with different quantities use that key simultaneously against a healthy database
- **THEN** one returns `201` and the other returns `409 IDEMPOTENCY_CONFLICT`
- **AND** exactly one booking and one completed idempotency record are committed, and availability reflects only the winning quantity

#### Scenario: Independent requests still compete for capacity
- **GIVEN** ten rooms are available for a nightly inventory with no bookings
- **WHEN** 50 valid simultaneous one-room requests use 50 distinct keys
- **THEN** exactly ten return `201` with distinct booking IDs, exactly forty return `409 INSUFFICIENT_CAPACITY`, and no response is a server error
- **AND** exactly ten booking rows totaling ten rooms and ten completed idempotency records are committed, with zero remaining rooms

### Requirement: Allow safe retries after a failed attempt

The system SHALL store replay results only for committed successes. Validation errors, business rejections and transaction rollbacks SHALL leave any previously committed key intact and SHALL NOT create an idempotency record, booking, or inventory deduction for the failed attempt. A key from an attempt that rolled back can be claimed on retry.

#### Scenario: A new booking is rejected by existing rules
- **WHEN** a request with an unused key targets missing inventory or requests more rooms than are available
- **THEN** it receives the original `404 NIGHTLY_INVENTORY_NOT_FOUND` or `409 INSUFFICIENT_CAPACITY` response and its key remains available for another attempt

#### Scenario: A booking attempt rolls back before commit
- **WHEN** an insert, snapshot write, or transient database failure aborts the booking transaction before commit
- **THEN** the attempt leaves no claim, booking, or inventory deduction, and a retry with the same key can succeed once the cause is removed and sufficient rooms are available

#### Scenario: An in-progress key claim exceeds the database wait limit
- **WHEN** a booking request times out trying to claim a key held by an uncommitted transaction
- **THEN** the request returns `503 IDEMPOTENCY_RETRY_LATER` in the common JSON format and makes no booking or inventory change
- **AND** the client can retry with the same key to replay the committed result or attempt the booking if the other transaction rolled back

#### Scenario: An unrelated persistence error occurs
- **WHEN** a booking request fails because of a database error outside the idempotency key claim
- **THEN** the system retains the existing integrity-conflict or server-error response as appropriate and leaves no partial booking or idempotency state
