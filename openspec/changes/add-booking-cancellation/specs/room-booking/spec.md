# Spec Delta

## MODIFIED Requirements

### Requirement: Retrieve booking and nightly availability

The system SHALL allow a booking to be retrieved by its identifier with its current status and cancellation timestamp. Nightly inventory SHALL remain retrievable by guest house, room type, and stay date with its stored available room count.

#### Scenario: Existing booking is retrieved
- **WHEN** a client requests a booking using its identifier
- **THEN** the system returns the booking's identifier, guest house, room type, stay date, room count, devotee name, and phone number, along with `CONFIRMED` status and a null `cancelledAt` for a confirmed booking

#### Scenario: Cancelled booking is still retrievable
- **WHEN** a client retrieves a cancelled booking by its identifier
- **THEN** the system returns its original booking details, `CANCELLED` status, and the timestamp recorded on the first successful cancellation

#### Scenario: Unknown booking is not found
- **WHEN** a client requests a booking identifier that does not exist
- **THEN** the system returns a not-found error

#### Scenario: Nightly availability is retrieved
- **WHEN** a client requests an existing guest house, its room type, and a stay date
- **THEN** the system returns the nightly total room capacity, check-in time, and stored available room count

#### Scenario: Unknown nightly inventory is not found
- **WHEN** a client requests a guest house, room type, and stay date without matching inventory
- **THEN** the system returns a not-found error

### Requirement: Enforce nightly capacity under concurrent bookings

The system SHALL enforce each nightly inventory's room capacity in the shared database across concurrent booking and cancellation requests, including requests served by independent application instances. Each new booking SHALL reserve its entire requested quantity. For each inventory, the total room count of committed `CONFIRMED` bookings plus remaining rooms SHALL equal total capacity, and remaining rooms SHALL stay between zero and total capacity.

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

#### Scenario: Booking and cancellation affect the same inventory concurrently
- **GIVEN** a five-room nightly inventory has one confirmed two-room booking and three rooms remaining before check-in
- **WHEN** a valid one-room booking with a new creation key and cancellation of the two-room booking run concurrently
- **THEN** booking creation returns `201` and cancellation returns `200`
- **AND** the database retains the cancelled two-room booking, commits one new confirmed one-room booking, and reports four rooms remaining

## ADDED Requirements

### Requirement: Cancel a confirmed booking before scheduled check-in

`POST /api/v1/bookings/{bookingId}/cancel` SHALL cancel a confirmed booking in full only while the current time is strictly before the scheduled check-in for its stay date in `Asia/Kolkata`. A successful cancellation SHALL return `200` with the existing booking details, `CANCELLED` status, and the recorded `cancelledAt` timestamp.

#### Scenario: Cancellation before check-in restores two rooms on a sold-out night
- **GIVEN** a nightly inventory has zero rooms available and contains a confirmed two-room booking whose scheduled check-in is in the future
- **WHEN** the client cancels the booking
- **THEN** the API returns `200` with the same booking ID and room count, `CANCELLED` status, and a cancellation timestamp
- **AND** the booking remains stored and exactly two rooms become available for that room type and night, as reported by both the availability API and the database
- **AND** other bookings and nightly inventories are unaffected

#### Scenario: Cancellation immediately before check-in succeeds
- **WHEN** a confirmed booking is cancelled immediately before its scheduled check-in instant
- **THEN** the API returns `200` and makes the entire booked quantity available again

#### Scenario: Cancellation exactly at check-in is rejected
- **WHEN** cancellation of a confirmed booking is evaluated at its scheduled check-in instant
- **THEN** the API returns `409 CANCELLATION_WINDOW_CLOSED` in the common JSON format and leaves the booking and availability unchanged

#### Scenario: Cancellation after check-in is rejected
- **WHEN** cancellation of a confirmed booking is evaluated after its scheduled check-in instant
- **THEN** the API returns `409 CANCELLATION_WINDOW_CLOSED` in the common JSON format and leaves the booking and availability unchanged

#### Scenario: Unknown booking cannot be cancelled
- **WHEN** a client submits a valid booking identifier that does not exist
- **THEN** the API returns `404 BOOKING_NOT_FOUND` in the common JSON format and leaves inventory unchanged

#### Scenario: Malformed booking identifier is rejected
- **WHEN** a client submits a malformed booking identifier
- **THEN** the API returns `400 MALFORMED_REQUEST` in the common JSON format and changes no booking or inventory

### Requirement: Restore inventory at most once per booking

The system SHALL restore only the booked quantity to the booking's own nightly inventory. An already cancelled booking SHALL return `200` with its original cancellation timestamp, even after the cutoff. Concurrent requests, including requests from independent application instances sharing a database, SHALL perform at most one cancellation and inventory restoration.

#### Scenario: Repeated cancellation returns the existing cancelled booking
- **GIVEN** a booking was cancelled before check-in
- **WHEN** a client cancels it again before, at, or after check-in
- **THEN** the API returns `200` with the same booking and original `cancelledAt` value and makes no additional inventory change

#### Scenario: Independent application instances cancel the same booking simultaneously
- **GIVEN** two application instances share a database containing a confirmed two-room booking before check-in
- **WHEN** both instances receive a cancellation request for that booking at the same time
- **THEN** both return `200` with the same cancelled booking and timestamp
- **AND** the database records one cancelled booking and exactly one two-room increase in availability

### Requirement: Commit cancellation and inventory restoration together

The system SHALL commit the booking status transition, cancellation timestamp, and inventory restoration in one transaction. An unsuccessful cancellation SHALL leave the booking and inventory unchanged. A restoration that would put availability above that night's total capacity SHALL fail.

#### Scenario: Inventory restoration fails during cancellation
- **WHEN** inventory restoration is rejected by the database or would exceed the nightly inventory's total capacity
- **THEN** the API returns an error in the common JSON format and the booking remains `CONFIRMED` with no cancellation timestamp or availability change

#### Scenario: Booking persistence fails after inventory restoration
- **WHEN** the inventory increase succeeds in the transaction and writing the cancelled booking fails
- **THEN** the API returns an error in the common JSON format and the inventory increase, status change, and cancellation timestamp are rolled back

### Requirement: Preserve booking creation replay after cancellation

Cancellation SHALL preserve the booking's original creation idempotency record. A matching creation retry SHALL return the original successful status and body. A booking lookup SHALL return the current `CANCELLED` state.

#### Scenario: The client retries the original creation request after cancellation
- **GIVEN** a booking created with an `Idempotency-Key` was subsequently cancelled
- **WHEN** the client resends the matching creation request with the original key
- **THEN** the API replays the original `201` response with the same booking ID and body and leaves the stored creation result intact
- **AND** it creates no second booking and deducts no rooms, and booking retrieval still reports `CANCELLED` with the original `cancelledAt`
