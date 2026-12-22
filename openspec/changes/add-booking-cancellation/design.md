# Design

## Context

`BookingService` creates bookings through P2's conditional inventory decrement and maps booking details for the creation response and `GET /api/v1/bookings/{bookingId}`. `Booking` has a positive room count and points to one `NightlyRoomInventory`. The inventory holds the stay date, local check-in time, total capacity, and available count. P2's modifying query flushes and clears the JPA persistence context, and H2 checks that availability stays within capacity.

P3's `BookingCreationService` and `BookingIdempotencyTransactions` return the stored creation status and JSON snapshot for matching retries without running booking creation again. `booking_idempotency` references the booking. `RoomBookingConfiguration` supplies the `Asia/Kolkata` `Clock`, and `ApiExceptionHandler` already formats malformed identifiers, not-found responses, business conflicts, and server errors. See the [proposal](proposal.md) and [cancellation acceptance scenarios](specs/room-booking/spec.md).

## Goals / Non-Goals

- Make a full cancellation a one-way booking transition with one inventory restoration, across concurrent requests and application instances.
- Preserve the original booking ID, original room quantity, and creation replay snapshot. Reuse P2's database-level capacity model and the existing transaction manager.
- Limit the change to cancellation and current booking status. Partial cancellation, customer access policy changes, financial operations, and receipt generation are outside P4.

## Decisions

### Booking state and HTTP responses

- Add `status` and `cancelled_at` to `room_bookings`. Map `CONFIRMED` and `CANCELLED` as named enum values using a `VARCHAR(9)` mapping. Default status to `CONFIRMED` both in the entity and in the schema. Store `cancelled_at` as a nullable instant with microsecond precision. Keep the original quantity and nightly inventory reference as the historical reservation. [Hibernate enum mapping on H2](https://docs.hibernate.org/orm/6.5/migration-guide/)
- Retain the positive room count constraint. Add a named booking state constraint requiring a null timestamp for `CONFIRMED` and a present timestamp for `CANCELLED`, with a non-null status column. Keep the nightly inventory's range check and the existing booking and idempotency foreign keys.
- Use `POST /api/v1/bookings/{bookingId}/cancel` with the existing UUID path binding. The booking ID identifies the cancellation, so the endpoint needs no cancellation key. Reuse the existing booking fields in the cancellation and retrieval JSON, adding `status` and `cancelledAt`. Return `cancelledAt` as an ISO timestamp with the business-zone offset for a cancelled booking, and `null` for a confirmed booking. Keep the creation `BookingResponse` and stored P3 snapshot representation dedicated to creation and replay.

| Outcome | Response |
| --- | --- |
| First successful cancellation or already cancelled | `200` with the current cancelled booking and its original `cancelledAt` |
| Malformed booking ID | `400 MALFORMED_REQUEST` through existing validation advice |
| Unknown booking ID | `404 BOOKING_NOT_FOUND` |
| Confirmed booking evaluated at or after check-in | `409 CANCELLATION_WINDOW_CLOSED` |
| Guarded restoration updates no row, booking lock times out, or another unexpected persistence failure occurs | Roll back and use the existing `500 INTERNAL_ERROR` path for unexpected failures, or the existing integrity-conflict mapping for a translated constraint violation. |

### Booking concurrency options

| Approach | Trade-off |
| --- | --- |
| Pessimistic write lock on the booking row | Selected. Once locked, the service can read the latest state, return a prior cancellation unchanged, and apply the check-in cutoff using the injected clock before deciding whether to restore rooms. A second cancellation waits for the first outcome and then reads the committed state. |
| Atomic conditional database update on the booking row | A transition guarded by `status = 'CONFIRMED'` can choose one winner. To enforce the cutoff after a contender's wait, the transition also needs a time condition evaluated with the inventory's scheduled check-in while respecting the injected clock, and a subsequent read to distinguish a prior success from an expired booking. The explicit booking lock keeps those decisions together. |

### Cancellation transaction and lock order

1. Enter one Spring-managed transaction and load the target `Booking` by ID with `PESSIMISTIC_WRITE`. Lock the booking row alone. Load its nightly inventory for the cutoff after locking, without acquiring an inventory write lock at this stage. If the booking is already `CANCELLED`, return its existing result before consulting the clock. [Spring Data JPA locking](https://docs.spring.io/spring-data/jpa/reference/3.5/jpa/locking.html)
2. For `CONFIRMED`, combine the linked inventory's persisted `stayDate` and `checkInTime` in `Asia/Kolkata`. Read `Clock.instant()` after acquiring the booking lock and compare it with that scheduled instant. A time equal to or later than check-in fails. Use the same sampled instant for `cancelledAt`, truncated to the database timestamp precision before saving and returning it. Apply the cutoff at this decision point even if the subsequent inventory update has to wait.
3. Restore the original positive `roomCount` with one modifying update on that inventory's primary key. Add the quantity to the database's current availability. Guard on `available_rooms <= total_rooms - :roomCount` so the addition stays within capacity without overflowing the count. Require exactly one affected row. A missing row or insufficient headroom is an invariant failure and leaves the transaction uncommitted. Keep the existing P2 decrement unchanged. [H2 write locks](https://h2database.github.io/html/features.html#multiple_connections)
4. Have the restore query flush and clear the persistence context as the P2 bulk query does. The database continues to hold the booking lock until the transaction ends. Reload the booking as a managed entity after the clear and set `CANCELLED` with the captured timestamp. Flush the booking update and map the response within the same transaction. The controller returns success after commit, when the restored rooms become available to other requests. If restoring or saving fails, roll back both writes. [Spring Data JPA modifying queries](https://docs.spring.io/spring-data/jpa/reference/3.5/jpa/query-methods.html#jpa.modifying-queries)

Cancellation acquires the existing booking row first and then its one nightly inventory row. P2/P3 creation may claim a creation key first, then acquires the inventory row and inserts a new booking UUID. It does not acquire the existing booking row held by cancellation. Cancellation leaves the creation key and snapshot untouched. This gives every cancellation the same lock order and keeps the P2 decrement and P4 increment serialized on the shared inventory row. Keep the existing finite H2 lock wait. [H2 lock timeout](https://h2database.github.io/html/commands.html#set_lock_timeout)

### Test strategy

- Use real H2 transactions and a controllable test `Clock`. Arrange the fixture before starting requests. Verify the cutoff at one instant immediately before check-in, exactly at check-in, and afterward. For the lock-wait boundary, hold the booking row in a separate JDBC transaction, observe the waiting session, advance the clock to check-in, and release the row. Verify rejection after the booking lock is acquired. Keep the clock override in test configuration and bound the wait.
- Exercise concurrent cancel requests in one application and across the existing two-JVM H2 TCP fixture. Reuse the P2 executor and latch coordination with committed fixture data. Use the same test clock in both application processes. Query the stored timestamp and availability after all transactions finish. For the booking/cancellation race, start with five total rooms and one confirmed two-room booking. Race its cancellation with a new one-room booking and verify the final four available rooms and one confirmed room booked.
- Force an inventory update failure and a booking state write failure after restoration using test-only database constraints. Verify each fails through the common error path and keeps both status and availability at their pre-request values. Exercise the headroom predicate directly against a fixture with inadequate headroom to verify the guard independently of the database range constraint.
- Preserve P1 reads and writes, P2 distinct-request contention cases, and P3 replay and idempotency conflict cases. Verify a creation retry after cancellation returns the byte-for-byte original JSON and status, consumes no inventory, and leaves the current booking cancelled.

## Technical Assumptions

- A booking refers to one existing nightly inventory. The current API has no operation that edits the schedule, remaps the booking to another inventory, or deletes a booking. P4 reads the persisted check-in schedule from that inventory.
- All writers share one database and its transaction manager. Each cancellation handles one booking and one inventory. The capacity invariant for existing data is the sum of confirmed booking quantities plus available rooms equalling total rooms.
- On this branch, the main `room-booking` spec contains P1 and P2. The completed P3 change and its implementation define the replay baseline. P4 adds the replay-after-cancellation requirement under the same capability without rewriting the P3 snapshot contract.

## Risks / Trade-offs

- **Some cancellation requests wait behind work on the same booking or inventory.** Keep transactions short and lock the booking by primary key before touching inventory. Treat database lock failures through the existing error envelope.
- **Bulk restoration can leave a stale JPA entity.** Clear after the update and reload the booking before persisting state or mapping its response.
- **Older deployments may have historic inventory drift.** Check the existing capacity invariant before enabling cancellation. A failed headroom guard reports an invariant failure and preserves the recorded state for investigation.

## Migration Plan

1. For fresh H2 databases, create the columns and named state constraint through the entity mapping. For existing databases, initialize `status` to `CONFIRMED` with a non-null database default and add the nullable `cancelled_at` column. Existing booking IDs, quantities, inventory counts, and P3 snapshot rows stay intact.
2. For an existing database, document a one-time, repeatable H2 schema upgrade that adds the columns if missing and installs the named state constraint if missing. Run it once with booking writers paused, using the existing schema initialization process and H2 tooling. Verify an existing populated P3 database upgrades with `CONFIRMED` and null `cancelled_at` rows, and that the upgraded schema validates on each shared instance. [H2 column and constraint DDL](https://h2database.github.io/html/commands.html#alter_table_add)
3. Enable cancellation after all instances use the upgraded schema and code. Preserve the status columns and prior P3 replay records when changing versions. During rollback to an older writer, keep cancellation traffic suspended and account for existing cancelled bookings in any availability audit.
4. Sync the completed P3 replay requirements into the main `room-booking` capability before archiving P4. P3 is still tracked as active on this branch, and the P4 proposal leaves its artifacts intact.
