# Tasks

## 1. Guest-house codes and safe schema upgrade

- [ ] 1.1 Add immutable, globally unique system-assigned guest-house codes using the database-backed code allocator; verify code format, stability, concurrent-safe uniqueness, and returned guest-house details with H2/API tests.
- [ ] 1.2 Add the repeatable H2 upgrade and preflight: assign codes deterministically to existing guest houses, preserve their IDs and names, and abort before schema/data changes if bookings or idempotency rows exist; verify both the empty-history upgrade and legacy-data refusal with integration tests.

## 2. Receipt persistence and financial-year allocation

- [ ] 2.1 Add booking `created_at` and `receipt_number` persistence plus the per-guest-house/year counter and its foreign-key, uniqueness, range, and global receipt constraints; verify entity mapping and invalid database writes against H2.
- [ ] 2.2 Implement receipt formatting and financial-year selection from one injected `Clock` instant in `Asia/Kolkata`; verify first/sequential values, 31 March, 1 April, exact midnight, six-digit formatting, and exhaustion at `999999` with controllable-clock tests.
- [ ] 2.3 Implement transactional counter locking and first-row initialization using the guest-house parent lock and recheck; verify concurrent initialization creates one counter and does not duplicate or skip committed receipt values.

## 3. Booking transaction, API, and lifecycle integration

- [ ] 3.1 Allocate receipts after successful inventory reservation in the existing booking transaction, requiring an active transaction for the allocator; verify missing-inventory and capacity rejections do not allocate, and forced booking/snapshot failures roll back receipt, inventory, booking, and idempotency state.
- [ ] 3.2 Add guest-house code and receipt number to creation, retrieval, cancellation, and idempotency snapshot responses; verify same-key retries return the same receipt, cancellation preserves it, and later bookings never reuse it.
- [ ] 3.3 Update the README booking and cancellation examples to show guest-house codes and receipt numbers; verify the documented payloads match the response records and receipt format.

## 4. Concurrency and regression verification

- [ ] 4.1 Verify simultaneous bookings for one guest house across different nightly inventories, independent guest-house sequences, and same-guest-house first-counter initialization using real H2 transactions; repeat shared-database contention across two application JVMs and assert no duplicate receipts.
- [ ] 4.2 Run `./mvnw clean verify` from `tdb-backend/`; verify all P1–P4 API, transaction, concurrency, retry, cancellation, and schema-upgrade regression tests pass alongside the P5 receipt tests.
