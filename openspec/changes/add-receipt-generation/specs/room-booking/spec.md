# Spec Delta

## MODIFIED Requirements

### Requirement: Create guest houses

The system SHALL allow an operator to create multiple guest houses, each with a nonblank name, a distinct identifier, and a system-assigned stable, globally unique code of 2 to 10 uppercase ASCII letters or digits.

#### Scenario: Guest house is created
- **WHEN** an operator submits a valid guest-house name
- **THEN** the system creates the guest house and returns its identifier, name, and code

#### Scenario: Multiple guest houses are independent
- **WHEN** an operator creates more than one guest house
- **THEN** each guest house has a distinct identifier and code and can own its own room types

#### Scenario: Guest-house code remains stable
- **WHEN** a guest house is used in later booking and receipt operations
- **THEN** the system continues to use the code assigned when that guest house was created

### Requirement: Book rooms for a devotee

The system SHALL allow a devotee booking to reserve a positive number of rooms for one room type and stay date under the selected guest house, with the devotee's name and phone number. Booking creation SHALL require a valid `Idempotency-Key` header and return the booking's unique receipt number.

#### Scenario: Booking is created within capacity
- **WHEN** a valid booking with an unused idempotency key is submitted for a room type belonging to the selected guest house and its nightly inventory has enough remaining rooms
- **THEN** the system creates the booking, assigns it a unique identifier and receipt number, and returns `201 Created` with the booking details and receipt number

#### Scenario: Booking without nightly inventory is rejected
- **WHEN** a new booking is submitted for a room type and stay date under the selected guest house with no nightly inventory
- **THEN** the system returns a not-found error and creates no booking

#### Scenario: Booking cannot use a room type from another guest house
- **WHEN** a new booking uses a room type that does not belong to the guest house in the request
- **THEN** the system returns a not-found error and creates no booking

### Requirement: Retrieve booking and nightly availability

The system SHALL allow a booking to be retrieved by its identifier with its current status, cancellation timestamp, and receipt number. Nightly inventory SHALL remain retrievable by guest house, room type, and stay date with its stored available room count.

#### Scenario: Existing booking is retrieved
- **WHEN** a client requests a confirmed booking using its identifier
- **THEN** the system returns the booking's identifier, guest house, room type, stay date, room count, devotee name, phone number, receipt number, `CONFIRMED` status, and a null `cancelledAt`

#### Scenario: Cancelled booking is still retrievable
- **WHEN** a client retrieves a cancelled booking by its identifier
- **THEN** the system returns its original booking details and receipt number, `CANCELLED` status, and the timestamp recorded on the first successful cancellation

#### Scenario: Unknown booking is not found
- **WHEN** a client requests a booking identifier that does not exist
- **THEN** the system returns a not-found error

#### Scenario: Nightly availability is retrieved
- **WHEN** a client requests an existing guest house, its room type, and a stay date
- **THEN** the system returns the nightly total room capacity, check-in time, and stored available room count

#### Scenario: Unknown nightly inventory is not found
- **WHEN** a client requests a guest house, room type, and stay date without matching inventory
- **THEN** the system returns a not-found error

### Requirement: Replay a successful booking for the same request

For a committed booking, the system SHALL retain its idempotency key, request identity, and original successful HTTP status and JSON body, including the receipt number. A valid request with the same key and the same normalized booking fields SHALL return that stored result without checking or reserving current inventory or allocating another receipt.

#### Scenario: The same request is sent twice
- **GIVEN** nightly inventory has ten available rooms and no bookings
- **WHEN** the client sends the same one-room booking twice with the same key
- **THEN** both responses are `201 Created` with the same booking ID, receipt number, and response body
- **AND** exactly one booking for one room and one completed idempotency record exist, with nine available rooms remaining

#### Scenario: A retry arrives after the original response is lost and inventory sells out
- **GIVEN** the original booking committed, the client lost its response, and no rooms remain
- **WHEN** the client resends the original request with the same key
- **THEN** the system returns the original `201` status, JSON body, booking ID, and receipt number without creating another booking or modifying inventory

#### Scenario: Equivalent requests have the same identity
- **GIVEN** a request committed with a particular key
- **WHEN** a valid retry reorders JSON properties, changes JSON formatting, or adds leading or trailing whitespace to the devotee name or phone number that is removed by booking creation
- **THEN** the system returns the original successful response and receipt number without adding committed records or changing inventory

### Requirement: Commit booking creation and inventory changes together

The system SHALL commit the availability decrement, receipt allocation, booking creation, and idempotency response snapshot in one database transaction. A rejected request or a booking transaction that fails before commit SHALL leave no booking row, receipt allocation, or availability change attributable to that request.

#### Scenario: A booking insert fails after capacity is reserved in the transaction
- **GIVEN** the inventory has enough rooms for an otherwise valid request
- **WHEN** the availability decrement and receipt allocation succeed but the database rejects the booking insert
- **THEN** the request returns an error in the existing JSON format, the database contains no booking from the request, the receipt counter is unchanged, and the available count equals its value before the request
- **AND** a subsequent valid request can reserve those rooms and receive the next available receipt once the cause of the insert failure is removed

## ADDED Requirements

### Requirement: Generate a financial-year receipt number for every booking

Every successfully created booking SHALL receive an immutable receipt number in the format `{GUESTHOUSE_CODE}/{FINANCIAL_YEAR}/{SEQUENCE}`. The financial year SHALL be determined from the booking creation timestamp in `Asia/Kolkata`; each guest house and financial year SHALL have an independent sequence formatted as six zero-padded digits, starting at `000001` and ending at `999999`.

#### Scenario: First receipt starts the guest-house financial-year sequence
- **GIVEN** a guest house has no receipts for the current financial year
- **WHEN** its first booking in that financial year is created
- **THEN** the receipt number ends with `/000001`

#### Scenario: Receipts are sequential within a guest house and financial year
- **GIVEN** a guest house has a committed receipt ending in `/000001` for a financial year
- **WHEN** another booking for that guest house is created during the same financial year
- **THEN** its receipt number ends in `/000002`

#### Scenario: A booking on 31 March belongs to the ending financial year
- **WHEN** a booking is created at 23:59:59 on 31 March 2027 in `Asia/Kolkata`
- **THEN** its receipt number uses financial year `2026-27`

#### Scenario: The financial-year sequence rolls over on 1 April
- **GIVEN** a guest house has receipts for financial year `2026-27`
- **WHEN** its first booking is created on 1 April 2027 in `Asia/Kolkata`
- **THEN** the receipt number uses financial year `2027-28` and sequence `000001`

#### Scenario: Exact local midnight uses the new financial year
- **WHEN** a booking is created at exactly 00:00 on 1 April 2027 in `Asia/Kolkata`
- **THEN** its receipt number uses financial year `2027-28`

#### Scenario: Guest houses have independent receipt sequences
- **GIVEN** two guest houses have no receipts for the same financial year
- **WHEN** each guest house receives its first booking in that financial year
- **THEN** each receipt uses its own guest-house code and sequence `000001`

### Requirement: Allocate receipt numbers safely under concurrent bookings

The system SHALL allocate receipt sequences using shared database state so concurrent requests and application instances cannot commit duplicate receipt numbers. The receipt number SHALL be globally unique, and initializing a missing guest-house/year counter SHALL be concurrency-safe.

#### Scenario: Concurrent bookings for one guest house receive distinct receipts
- **GIVEN** concurrent valid bookings target different nightly inventories for one guest house in the same financial year
- **WHEN** the bookings are committed simultaneously through one or more application instances sharing the database
- **THEN** each booking receives a distinct receipt number and the committed sequence values contain no duplicates

#### Scenario: Concurrent first bookings initialize one counter
- **GIVEN** no receipt counter exists for a guest house and financial year
- **WHEN** two valid bookings for that guest house and year are committed concurrently
- **THEN** exactly one counter is created and the two bookings receive distinct sequential receipt numbers beginning with `000001`

#### Scenario: Different guest houses allocate independently
- **GIVEN** two guest houses receive bookings concurrently for the same financial year
- **WHEN** their receipts are allocated
- **THEN** each guest house maintains its own sequence and neither guest house's allocation changes the other's sequence

### Requirement: Roll back receipt allocation when booking creation fails

Receipt allocation SHALL participate in the existing booking transaction with inventory reservation, booking persistence, and idempotency snapshot persistence. A rejected or rolled-back booking SHALL NOT consume a receipt number.

#### Scenario: A booking rejected by existing rules consumes no receipt
- **WHEN** a booking with an unused idempotency key targets missing inventory or exceeds available capacity
- **THEN** it receives the existing error response and no receipt number or sequence increment is committed

#### Scenario: A failed transaction leaves no sequence gap
- **GIVEN** a guest house's last committed receipt sequence is `000001`
- **WHEN** a later booking allocates `000002` but its transaction fails before commit
- **THEN** the booking, inventory change, idempotency result, and counter increment are rolled back
- **AND** the next successful booking receives `000002`

#### Scenario: Sequence exhaustion does not wrap
- **GIVEN** the guest-house financial-year sequence has reached `999999`
- **WHEN** another booking is submitted in that same financial year
- **THEN** the system rejects it with `409 RECEIPT_SEQUENCE_EXHAUSTED` in the common JSON format and does not create a booking or change inventory or the counter

### Requirement: Preserve receipt numbers after cancellation

A cancelled booking SHALL retain its original receipt number. Cancellation and repeated cancellation SHALL NOT allocate or reuse receipt numbers.

#### Scenario: Cancellation retains the original receipt
- **GIVEN** a booking has a receipt number and is eligible for cancellation
- **WHEN** the booking is cancelled
- **THEN** the cancellation response and later booking retrieval return the same receipt number and the booking remains stored as `CANCELLED`

#### Scenario: A later booking does not reuse a cancelled receipt
- **GIVEN** a booking with a receipt number is cancelled
- **WHEN** another booking is created for the same guest house and financial year
- **THEN** the new booking receives a later sequence value and the cancelled booking retains its original receipt

### Requirement: Upgrade receipt data without silently changing existing bookings

The P5 schema upgrade SHALL preserve existing guest-house, booking, cancellation, inventory, and idempotency data. Because existing bookings have no recoverable creation timestamp or receipt, the upgrade SHALL stop before changing data when any booking rows exist.

#### Scenario: Upgrade is refused when legacy bookings exist
- **GIVEN** the database contains one or more bookings created before receipt generation
- **WHEN** the P5 schema upgrade is run
- **THEN** the upgrade fails with a clear migration error, leaves existing rows and P3 response snapshots unchanged, and does not delete or recreate data

#### Scenario: Empty booking history can be upgraded
- **GIVEN** the database contains guest houses but no bookings
- **WHEN** the P5 schema upgrade is run
- **THEN** existing guest houses receive stable unique codes, the receipt schema is initialized, and all guest houses remain available for booking
