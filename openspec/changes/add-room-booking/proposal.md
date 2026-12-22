# Proposal

## Why

The temple board needs to manage multiple guest houses, each with its own room types and nightly capacity, and accept bookings against the correct property. This is the first functional milestone, so it establishes guest-house-scoped booking behavior without pulling in concurrency enhancements, retries, cancellation, or receipt generation.

## What Changes

- Add guest-house creation and allow each guest house to own multiple room types.
- Add separate nightly inventory for each room type and stay date.
- Add guest-house-scoped booking creation for one or more rooms, booking lookup by identifier, and nightly availability lookup.
- Validate requests and return consistent JSON errors for validation, missing resources, and insufficient capacity.
- Persist bookings and nightly inventory with transactional booking operations and database constraints. Store both total and available room counts; initialize availability from total capacity and decrement it in the same transaction as each successful booking.
- Add automated tests for successful booking, capacity calculations/rejection, lookups, validation, and error responses.

## Capabilities

### New Capabilities

- `room-booking`: Guest houses and their room-type catalogs, nightly inventory, booking creation and lookup, remaining availability, and consistent errors.

### Modified Capabilities

None.

## Impact

- Adds a `room-booking` feature area in the existing Spring Boot application, including guest-house and room-type resources, REST controllers, request/response DTOs, persistence models/repositories, application services, validation, and centralized error handling as needed.
- Adds persistence constraints for room-type names unique within a guest house, one inventory row per room type and stay date, positive total capacity and booking room counts, and available room counts between zero and total capacity.
- Uses the existing Java 21, Spring Boot, Spring Data JPA, Hibernate, H2, Bean Validation, and test stack; no new services or infrastructure.
- Booking-capacity checks and availability decrements are transactional but are not protected against simultaneous requests in this milestone. Database-level concurrency protection is explicitly deferred to P2.
