# Proposal

## Why

Temple board auditors need every booking to have a durable, unique receipt number that can be reconciled by guest house and financial year. The current booking flow has no receipt identifier or booking creation timestamp, so it cannot produce or safely replay that number.

## What Changes

- Assign each guest house a stable, globally unique system-generated code and expose it with guest-house details.
- Give each successfully created booking an immutable receipt number in the format `{GUESTHOUSE_CODE}/{FINANCIAL_YEAR}/{SEQUENCE}`. Determine the financial year from one captured booking-creation timestamp in `Asia/Kolkata`, not from the stay date.
- Allocate a separate sequential counter for each guest house and financial year, starting at `000001`; use database locking and constraints to protect concurrent allocation and prevent overflow or wraparound.
- Include the receipt number in booking creation, retrieval, cancellation, and P3 idempotent replay responses. Keep the receipt on cancelled bookings and never reuse it.
- Keep receipt allocation, inventory reservation, booking persistence, and idempotency snapshot persistence within the existing booking transaction.
- Add an in-place schema upgrade and real-H2 integration tests. If the upgrade finds any existing booking rows, it must stop without deleting or rewriting them; this proposal assumes no legacy bookings are present.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `room-booking`: include stable guest-house codes and financial-year receipt generation in booking creation, retrieval, cancellation, retries, and concurrent booking behavior.

## Impact

- Updates the guest-house and booking persistence models, repositories, booking transaction flow, response records, and booking creation/replay mapping in the existing room-booking feature.
- Adds database-backed guest-house-code and per-guest-house/per-financial-year receipt allocation state, receipt uniqueness constraints, and an additive H2 schema upgrade.
- Changes successful booking response JSON by adding `receiptNumber`; guest-house responses expose their generated code. No request-body field or new dependency is required.
- Uses the existing Java 21, Spring Boot, Spring Data JPA, Hibernate, H2, Maven, injected `Clock`, and test stack. No payment, PDF, or infrastructure service is introduced.
