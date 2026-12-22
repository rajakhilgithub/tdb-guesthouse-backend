# Design

## Context

See [proposal.md](proposal.md) for motivation and scope and [the room-booking delta](specs/room-booking/spec.md) for observable behavior. P1–P4 share one feature package. Booking creation currently enters `BookingIdempotencyTransactions.create`, claims a key, conditionally decrements one inventory row, persists `Booking`, and stores a JSON response snapshot in one transaction. Cancellation locks the booking before restoring its inventory. Guest houses currently have a UUID and name but no business code; bookings have no creation timestamp.

The development database uses file-backed H2 with Hibernate `ddl-auto=update`; tests use in-memory H2. There is no Flyway or Liquibase migration framework. P4 uses an explicit H2 schema-upgrade script. The application already provides an injectable `Clock` in `Asia/Kolkata`.

## Goals / Non-Goals

**Goals:**

- Allocate one immutable receipt per committed booking, with a separate sequence for each guest house and financial year.
- Keep allocation correct across application instances and under concurrent initialization of the first counter row.
- Keep receipt allocation, the inventory decrement, booking row, and P3 response snapshot atomic.
- Preserve the receipt through P3 replay and P4 cancellation.
- Add a safe H2 upgrade path that does not alter a database containing legacy bookings.

**Non-Goals:**

- Reconstructing receipt numbers or historical creation times for existing bookings. The agreed rollout assumption is an empty booking table; a populated database is rejected for a separately approved backfill.
- Payments, accounting ledgers, PDF generation, partial cancellation, or new external services.
- Changing P1 capacity rules, P2 locking, P3 request identity, or P4 cancellation policy.

## Decisions

### Persist and generate stable guest-house codes

Add a non-null, globally unique `code` to `guest_houses`. The guest-house create request remains unchanged; the service assigns the code and returns it in `GuestHouseResponse` and booking details. Treat the stored value as immutable.

Use one database-backed singleton code allocator, locked only during guest-house creation. Generate `GH` plus an eight-digit decimal value, for example `GH00000001`; this is within the agreed 2–10 uppercase alphanumeric format and does not derive identity from a mutable display name. Enforce uniqueness on `guest_houses.code`. Refuse allocation rather than wrap after `GH99999999`. This is separate from receipt allocation; guest-house creation is infrequent and does not serialize booking requests.

For existing guest houses in an otherwise empty booking database, assign codes deterministically by guest-house UUID order and seed the allocator to the highest assigned value. This preserves current guest-house identifiers and names.

**Alternative considered:** Require an operator-provided code such as `SNG`. This would make guest-house creation dependent on new request input and could collide with existing clients. The selected system assignment keeps the existing create request compatible; the trade-off is that generated codes are identifiers, not board-selected abbreviations.

### Store booking creation time and receipt number

Add immutable `created_at` and `receipt_number` columns to `room_bookings`. Store the timestamp as an `Instant` with the same microsecond precision used by the existing cancellation timestamp. Store the complete formatted receipt string and add a global unique constraint. Keep receipt data on the booking row so cancellation cannot remove it.

After a valid request has reserved inventory, capture `Instant createdAt = clock.instant()` exactly once. Derive the financial-year start from `createdAt.atZone(Asia/Kolkata).toLocalDate()`: dates from 1 April through 31 March use the year in which the April began. Persist that same instant on the booking. Do not use the stay date or P3 idempotency claim time; the latter can precede booking creation and may cross a financial-year boundary.

Format the financial year as `YYYY-YY` and the sequence with six zero-padded digits. A counter at `999999` is exhausted for that guest house/year; fail with `409 RECEIPT_SEQUENCE_EXHAUSTED` and do not wrap or produce a seven-digit value.

**Alternative considered:** Calculate the next value with `COUNT(*) + 1`, `MAX(sequence) + 1`, a JVM lock, or a database sequence. These can race across application instances or consume values outside the booking transaction. Use a transactional counter row instead.

### Use a database-backed per-guest-house/year receipt counter

Add a `receipt_counters` table with:

- `guest_house_id` referencing `guest_houses`;
- `financial_year_start`;
- `last_sequence`, constrained to `0..999999`;
- a composite primary key or unique constraint on `(guest_house_id, financial_year_start)`.

Lock an existing counter row with a pessimistic write lock, increment it, and format the resulting number. The booking's globally unique `receipt_number` constraint is the final integrity guard.

For a missing counter, do not attempt to lock the nonexistent row. First lock the owning `GuestHouse` row with `PESSIMISTIC_WRITE`, then recheck the counter under that lock. Create it at `000001` if it is still absent; otherwise lock and increment the row created by the competing transaction. Every initializer follows the same order. The guest-house lock is needed only for initialization, so established counters for different years can proceed independently.

When two first requests arrive together, both can observe the missing row, but only one can hold the parent guest-house lock. The winner inserts the counter and commits. The waiter then acquires the parent lock, rechecks, and increments that row. If the winner rolls back, the waiter sees no committed counter and creates the first one. This avoids relying on locks for missing rows; the composite unique constraint remains a defensive invariant.

**Alternative considered:** Attempt an insert and recover from a unique-key violation. That relies on exception-driven retry after a failed transaction and is less direct with the existing Spring transaction boundaries. The parent-row lock gives an explicit, database-coordinated initialization point.

### Allocate only inside the existing booking transaction

Keep the current flow and add receipt allocation after the conditional inventory decrement succeeds and before inserting the booking:

1. Claim the idempotency key (existing P3 behavior).
2. Resolve and reserve the selected nightly inventory (existing P2 conditional update).
3. Capture the booking creation instant, derive its financial year, and allocate a receipt.
4. Persist the booking with `created_at` and `receipt_number`.
5. Serialize the updated `BookingResponse` and persist the idempotency response snapshot.
6. Commit all writes together.

Run the allocator with `Propagation.MANDATORY`; it must join the transaction opened by `BookingIdempotencyTransactions.create` and must not use `REQUIRES_NEW`. `BookingService.create` already joins that transaction. Missing inventory and insufficient capacity fail before counter allocation. Any later persistence or snapshot failure rolls back the counter increment along with inventory, booking, and idempotency changes, so the next successful booking gets the same number that the failed attempt tried to use.

The P3 duplicate-key path calls `replay` instead of booking creation. It therefore neither locks nor increments a receipt counter. New P3 snapshots contain `guestHouseCode` and `receiptNumber`; replay returns the stored body and original status unchanged.

Lock order remains: idempotency claim, inventory row, then receipt counter (or, only for counter initialization, the guest-house parent row), followed by booking insert and response snapshot. Cancellation continues to lock an existing booking and then its inventory; it does not allocate or modify receipts. Different guest houses use different counter rows and parent locks. Keep counter work short and perform no external calls while holding locks.

### Extend response records without changing request identity

Add `guestHouseCode` and `receiptNumber` to the booking response record, and expose the code in the guest-house create response. Booking retrieval and cancellation already wrap the same booking response, so they inherit the receipt field while preserving P4 status and `cancelledAt`. The P3 JSON snapshot is serialized from this same record after receipt allocation. Do not add code or receipt fields to the P3 idempotency fingerprint: they are server-owned values, not request identity.

Existing P3 snapshots necessarily reference booking rows through a foreign key. The migration preflight below rejects any existing booking rows (and checks for any idempotency rows), so it never returns a pre-P5 snapshot without a receipt and does not rewrite a historical response body.

## Risks / Trade-offs

- **A busy guest house serializes receipts for its existing counter row.** The sequence is inherently ordered; lock only the applicable row and hold it only until the short booking transaction commits.
- **First-counter initialization can block bookings for the same guest house.** Use the parent lock only after an initial counter lookup finds no row; other guest houses and established financial-year counters remain independent.
- **Counter/booking lock ordering could deadlock with other write paths.** Allocate after inventory reservation; keep cancellation's existing booking-then-inventory order and never have receipt allocation lock an existing booking row.
- **A code or receipt allocator reaches its fixed format limit.** Reject explicitly before arithmetic overflow; never wrap or silently lengthen the receipt sequence.
- **An existing deployment may contain bookings without P5 metadata.** Stop migration before schema changes when any booking or idempotency row exists. Preserve that database and require an explicitly approved historical backfill plan rather than inventing dates or receipts.
- **Hibernate schema update alone cannot safely backfill populated tables.** Use a reviewed, repeatable H2 upgrade script and preflight; use `ddl-auto=validate` for the upgraded deployment. Keep ordinary fresh local/test database creation on the existing Hibernate path.

## Migration Plan

1. Stop booking writers and run a preflight against the existing H2 database. If `room_bookings` or `booking_idempotency` contains any rows, fail with a clear migration error before applying DDL or data changes. Do not delete, recreate, or partially backfill those rows. This implements the agreed assumption that P5 starts with no legacy bookings.
2. For an empty booking history, run an idempotent H2 upgrade that adds `guest_houses.code`, the allocator state, `room_bookings.created_at` and `receipt_number`, and the receipt counter table and constraints. Assign codes to any existing guest houses in UUID order and initialize the guest-house code allocator accordingly. Initialize the receipt counters empty.
3. Start the new application with `spring.jpa.hibernate.ddl-auto=validate` for the upgraded database. Retain `update` for fresh local development only. Verify existing guest-house identifiers and names remain unchanged and have stable unique codes.
4. If the preflight fails, leave the old schema and data untouched and do not deploy the P5 writer. A later historical backfill requires a separate approved policy for missing P1/P2 creation times and receipt assignment.

## Test Strategy

- Use a controllable `Clock` with the business zone to test 31 March, 1 April, exact local midnight, and a request that crosses the date boundary while waiting for inventory or a counter.
- Use Spring Boot integration tests with real H2 transactions to verify first and sequential receipts, six-digit formatting, independent guest-house/year counters, sequence exhaustion, and global receipt uniqueness.
- Exercise simultaneous bookings for one guest house across different nightly inventories, concurrent first-counter initialization, and two application JVMs sharing H2. Assert exactly one counter per guest house/year and distinct, consecutive committed receipts.
- Force booking-row and idempotency-snapshot persistence failures after allocation; assert the counter, inventory, booking, and response snapshot all roll back. Verify missing inventory and insufficient capacity do not touch counters.
- Verify sequential and concurrent same-key retries return the same stored receipt without another allocation; verify cancellation and repeated cancellation preserve it and the next booking does not reuse it.
- Test migration against an empty populated-guest-house database and a legacy database containing bookings and idempotency snapshots. The former upgrades without changing existing guest-house identity; the latter aborts with all data unchanged.
- Run existing P1–P4 regression tests and `./mvnw clean verify` from `tdb-backend/`.
