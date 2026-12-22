# Proposal

## Why

Devotees need to cancel a booking they can no longer use before scheduled check-in. Returning those rooms to the same nightly inventory makes them immediately available for another booking.

## What Changes

- Add `POST /api/v1/bookings/{bookingId}/cancel` for full cancellation. Keep the booking and its original room count, record the `CANCELLED` status and cancellation time, and restore the full quantity to the original inventory in one transaction.
- Reject a confirmed booking's cancellation at or after its scheduled check-in in `Asia/Kolkata`. Return `200` for an already cancelled booking, including after check-in, with its original cancellation timestamp and no additional inventory restoration.
- Expose `status` and `cancelledAt` on booking retrieval and cancellation responses. Existing bookings start as `CONFIRMED`. Booking creation and P3 replay retain their existing response contract.
- Protect concurrent cancellations across application instances and preserve the P2 capacity invariant when cancellation and booking creation compete for the same inventory.
- Keep P4 scoped to full cancellation. Partial cancellation, refunds, payment processing, receipt generation, and new infrastructure are outside scope.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `room-booking` supports full cancellation, current booking status, and restoring inventory exactly once while preserving booking creation and safe retries.

## Impact

- Update the room-booking controller, service, model, repositories, and retrieval response. Reuse the common JSON error envelope and the existing business `Clock`.
- Add booking status and cancellation timestamp columns to `room_bookings` with defaults that preserve existing bookings. Keep `booking_idempotency` and stored P3 creation responses intact.
- Extend the Java 21, Spring Boot, Spring Data JPA, Hibernate, H2, Maven, and JUnit 5 tests. The primary acceptance cases restore exactly two rooms on a sold-out night and reject a cancellation after scheduled check-in.
