# Proposal

## Why

A guest-house counter can lose the response after the server commits a booking. Resending that request currently creates another booking whenever capacity remains, so one customer request can consume inventory twice.

## What Changes

- **BREAKING** `POST /api/v1/guest-houses/{guestHouseId}/bookings` requires a client-generated `Idempotency-Key` header. Clients generate a unique key for each new logical booking and reuse it for retries. Missing or invalid keys receive the existing JSON validation response with HTTP `400`.
- Replay the original successful status and booking response for the same key and normalized request. Return `409 IDEMPOTENCY_CONFLICT` if that key already belongs to a different successful request. Treat different keys as independent requests, even when their booking details match.
- Claim the key in the shared database before reserving inventory. Commit the key, P2 reservation, booking, and response snapshot together. Concurrent duplicates across any application instance consume inventory once and return the committed result when available.
- Keep rejected and rolled-back attempts eligible for retry with the same key. Bound the wait on an in-progress claim and return a retryable response if the wait expires.
- Keep this change scoped to P3. Cancellation, receipts, and additional infrastructure are outside its scope.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `room-booking` requires an idempotency key for booking creation and defines how successful responses replay, how conflicting reuse is rejected, and how these operations preserve availability.

## Impact

- Update the booking POST controller, response handling, booking module persistence and transaction flow, and API examples. Existing clients must send the new header before traffic switches to P3.
- Add a database-backed idempotency record using the existing Java 21, Spring Boot, Spring Data JPA, Hibernate, H2, Maven, and JUnit 5 stack. Keep the P2 conditional inventory update as the reservation operation for each new logical booking.
- Extend the in-memory H2 and shared H2 TCP integration tests. The primary acceptance case sends the same request twice and verifies identical `201` responses and booking IDs, exactly one stored booking, and exactly one inventory deduction.
