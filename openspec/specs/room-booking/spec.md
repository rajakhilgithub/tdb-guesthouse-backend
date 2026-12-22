# room-booking Specification

## Purpose

Provides an API to manage multiple guest houses, their room types and nightly capacity, book rooms for devotees, and retrieve bookings and remaining availability.

## Requirements

### Requirement: Create guest houses

The system SHALL allow an operator to create multiple guest houses, each with a nonblank name and a distinct identifier.

#### Scenario: Guest house is created
- **WHEN** an operator submits a valid guest-house name
- **THEN** the system creates the guest house and returns its identifier and name

#### Scenario: Multiple guest houses are independent
- **WHEN** an operator creates more than one guest house
- **THEN** each guest house has a distinct identifier and can own its own room types

### Requirement: Register room types within a guest house

The system SHALL allow an operator to create multiple room types under a guest house, with each room-type name unique without regard to letter case within that guest house.

#### Scenario: Room types are created under a guest house
- **WHEN** an operator submits valid distinct room-type names for an existing guest house
- **THEN** the system creates each room type associated with that guest house

#### Scenario: Same room-type name is allowed in another guest house
- **WHEN** an operator creates a room type with a name already used under a different guest house
- **THEN** the system creates the room type under the selected guest house

#### Scenario: Duplicate room-type name within one guest house is rejected
- **WHEN** an operator submits a name that matches a room type in the same guest house without regard to letter case
- **THEN** the system rejects the request as a conflict and does not create another room type

#### Scenario: Room type cannot be created under an unknown guest house
- **WHEN** an operator creates a room type using an unknown guest-house identifier
- **THEN** the system returns a not-found error and creates no room type

### Requirement: Maintain nightly room inventory

The system SHALL allow an operator to create one nightly inventory entry for a room type belonging to a guest house and stay date, including its check-in time and positive total room capacity.

#### Scenario: Nightly inventory is created
- **WHEN** an operator submits a guest house, one of its room types, a stay date, check-in time, and positive capacity for a date without existing inventory
- **THEN** the system stores the nightly inventory with `available_rooms` initialized to `total_rooms` and returns both counts

#### Scenario: Duplicate nightly inventory is rejected
- **WHEN** an operator creates inventory for a room type and stay date that already have an inventory entry
- **THEN** the system rejects the request as a conflict and preserves the existing inventory

#### Scenario: Room type from another guest house is not accepted
- **WHEN** an operator creates nightly inventory using a guest-house identifier and a room-type identifier that do not belong together
- **THEN** the system returns a not-found error and creates no inventory

### Requirement: Book rooms for a devotee

The system SHALL allow a devotee booking to reserve a positive number of rooms for one room type and stay date under the selected guest house, with the devotee's name and phone number.

#### Scenario: Booking is created within capacity
- **WHEN** a valid booking is submitted for a room type belonging to the selected guest house and its nightly inventory has enough remaining rooms
- **THEN** the system creates the booking, assigns it a unique identifier, and returns the booking details

#### Scenario: Booking without nightly inventory is rejected
- **WHEN** a booking is submitted for a room type and stay date under the selected guest house with no nightly inventory
- **THEN** the system returns a not-found error and creates no booking

#### Scenario: Booking cannot use a room type from another guest house
- **WHEN** a booking uses a room type that does not belong to the guest house in the request
- **THEN** the system returns a not-found error and creates no booking

### Requirement: Keep nightly remaining availability accurate

The system SHALL store the available room count for each nightly inventory, initialize it to the total room capacity, and report this stored count scoped to the guest house, room type, and stay date. For a successful booking, the system SHALL decrement available rooms by the booked room count in the same transaction that persists the booking. It SHALL reject a booking that exceeds available rooms without persisting the booking or changing availability.

#### Scenario: Remaining rooms reflect a successful booking
- **WHEN** nightly inventory has eight rooms and a devotee books two rooms
- **THEN** the system persists the booking, decrements available rooms from eight to six, and reports six available rooms for that room type and stay date

#### Scenario: Booking exceeding remaining capacity is rejected
- **WHEN** a booking requests more rooms than remain for the selected room type and stay date
- **THEN** the system returns a conflict error, leaves existing bookings and available rooms unchanged, and does not create the rejected booking

#### Scenario: Booking failure rolls back the availability decrement
- **WHEN** a booking cannot be committed after its availability decrement has been attempted
- **THEN** the system rolls back both the decrement and booking persistence

### Requirement: Retrieve booking and nightly availability

The system SHALL allow a booking to be retrieved by its identifier and nightly inventory to be retrieved by guest house, room type, and stay date with its stored available room count.

#### Scenario: Existing booking is retrieved
- **WHEN** a client requests a booking using its identifier
- **THEN** the system returns the booking's identifier, guest house, room type, stay date, room count, devotee name, and phone number

#### Scenario: Unknown booking is not found
- **WHEN** a client requests a booking identifier that does not exist
- **THEN** the system returns a not-found error

#### Scenario: Nightly availability is retrieved
- **WHEN** a client requests an existing guest house, its room type, and a stay date
- **THEN** the system returns the nightly total room capacity, check-in time, and stored available room count

#### Scenario: Unknown nightly inventory is not found
- **WHEN** a client requests a guest house, room type, and stay date without matching inventory
- **THEN** the system returns a not-found error

### Requirement: Validate room booking requests

The system SHALL reject malformed or invalid requests with a clear client error and SHALL NOT persist partial room type, inventory, or booking data.

#### Scenario: Required values and positive counts are validated
- **WHEN** a request omits a required value, provides a blank guest-house, room-type, or devotee name or phone number, or provides a non-positive room count or capacity
- **THEN** the system returns a client error identifying the invalid fields and persists no data from that request

#### Scenario: Invalid date or check-in time is rejected
- **WHEN** a request contains a date or check-in time that cannot be parsed in the documented API format
- **THEN** the system returns a clear client error and persists no data from that request

### Requirement: Use a consistent JSON error response

The system SHALL return every API error using the same JSON structure containing a timestamp, HTTP status, stable error code, human-readable message, request path, and field-error list.

#### Scenario: Validation error uses the common response
- **WHEN** a request fails input validation
- **THEN** the response uses the common JSON error structure with a client-error status and field details

#### Scenario: Resource and capacity errors use the common response
- **WHEN** a requested guest house, room type, booking, or nightly inventory does not exist, or a booking exceeds remaining capacity
- **THEN** the response uses the same JSON structure with the appropriate not-found or conflict status and error code

### Requirement: Enforce nightly capacity under concurrent bookings

The system SHALL enforce each nightly inventory's room capacity in the shared database across concurrent booking requests, including requests served by independent application instances. Each successful booking SHALL reserve its entire requested quantity. For each inventory, committed rooms booked plus remaining rooms SHALL equal total capacity, and remaining rooms SHALL stay at or above zero.

#### Scenario: Fifty simultaneous requests compete for ten rooms
- **GIVEN** nightly inventory has ten available rooms and no bookings
- **WHEN** 50 valid simultaneous booking requests each request one room from that inventory
- **THEN** exactly ten responses are `201 Created` with distinct booking identifiers and exactly forty are `409 Conflict` with code `INSUFFICIENT_CAPACITY`
- **AND** no response is a server error
- **AND** the availability API and database report zero remaining rooms
- **AND** the database has exactly ten booking rows for that inventory, totaling ten rooms, with identifiers matching the successful responses

#### Scenario: Requests compete for the last room
- **GIVEN** one room remains for a nightly inventory
- **WHEN** two valid requests each request one room simultaneously
- **THEN** exactly one returns `201 Created` and the other returns `409 INSUFFICIENT_CAPACITY`
- **AND** one new booking for one room is committed and zero rooms remain

#### Scenario: Concurrent requests reserve different quantities
- **GIVEN** five rooms are available for a nightly inventory with no bookings
- **WHEN** valid concurrent requests ask for two, three, and four rooms respectively
- **THEN** either the two-room and three-room requests succeed with zero rooms remaining, or the four-room request succeeds with one room remaining
- **AND** every other request returns `409 INSUFFICIENT_CAPACITY` and the committed booking rows and room counts match exactly the successful requests

#### Scenario: Separate inventories retain independent capacity
- **GIVEN** three inventories each have one available room, two for different nights of one room type and a third for another room type on the first night
- **WHEN** two valid one-room requests per inventory arrive concurrently
- **THEN** each inventory independently has one `201 Created` and one `409 INSUFFICIENT_CAPACITY`, one committed booking for one room, and zero remaining rooms

#### Scenario: Independent application instances share one capacity limit
- **GIVEN** two application instances in separate JVMs use the same relational database containing ten available rooms and no bookings for one nightly inventory
- **WHEN** 50 simultaneous one-room requests for that inventory are split between both instances, with 25 sent to each
- **THEN** the combined responses contain exactly ten `201 Created`, forty `409 INSUFFICIENT_CAPACITY`, and no server errors
- **AND** availability reads through both instances report zero remaining rooms and the shared database contains exactly ten one-room bookings for the successful response identifiers

### Requirement: Commit booking creation and inventory changes together

The system SHALL commit the availability decrement and booking creation in one database transaction. A rejected request or a booking transaction that fails before commit SHALL leave no booking row or availability change attributable to that request.

#### Scenario: A booking insert fails after capacity is reserved in the transaction
- **GIVEN** the inventory has enough rooms for an otherwise valid request
- **WHEN** the inventory decrement succeeds and the database rejects the booking insert
- **THEN** the request returns an error in the existing JSON format, the database contains no booking from the request, and the available count equals its value before the request
- **AND** a subsequent valid request can reserve those rooms once the cause of the insert failure is removed

### Requirement: Distinguish capacity rejection from database failures

The system SHALL use `409 INSUFFICIENT_CAPACITY` only when the database determines the valid request cannot be satisfied by the selected inventory's available rooms. Missing or mismatched inventory SHALL retain its P1 not-found response. Database lock timeouts and unexpected infrastructure failures SHALL use the existing server error response. All errors SHALL use the existing JSON format.

#### Scenario: Insufficient availability uses the existing capacity conflict
- **WHEN** a valid request exceeds the available rooms in its matching inventory
- **THEN** the system returns `409 INSUFFICIENT_CAPACITY` with `timestamp`, `status`, `code`, `message`, `path`, and an empty `fieldErrors` list
- **AND** the rejected request creates no booking and consumes no inventory

#### Scenario: A booking request reaches the database lock wait limit
- **GIVEN** another transaction holds the inventory write lock beyond its configured wait limit while rooms are available
- **WHEN** a valid booking request times out waiting for that lock
- **THEN** the API returns `500 INTERNAL_ERROR` in the existing JSON format and the timed-out request creates no booking and consumes no inventory

#### Scenario: P1 validation and scoping still apply
- **WHEN** a booking request is malformed, fails validation, or refers to missing or mismatched inventory
- **THEN** the system returns the corresponding P1 `400` or `404` response and error code in the existing JSON format
- **AND** the rejected request creates no booking and consumes no inventory
