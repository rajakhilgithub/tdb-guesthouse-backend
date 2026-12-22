# Spec Delta

## ADDED Requirements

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
