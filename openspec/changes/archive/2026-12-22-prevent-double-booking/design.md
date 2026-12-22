# Design

## Context

[The proposal](proposal.md) describes the P2 change. P1's `BookingController` validates `BookingRequest` before calling `BookingService.create`. The service already uses one transaction to look up the inventory scoped by guest house, room type, and stay date, check `availableRooms`, decrement the managed entity, and save a `Booking` through `BookingRepository`. The nightly availability endpoint reads the stored count.

With one room left, two transactions can both read one and write zero while saving separate booking rows. The second write overwrites the first decrement. P1's database range check still passes because zero is valid, and each booking row independently satisfies its foreign key and positive room-count constraints. P1 makes each booking atomic while concurrent transactions make their capacity decisions independently.

Spring Boot 3.5.3 manages H2 2.3.232 in this project. The default datasource opens an embedded file database with Hibernate `ddl-auto=update`. Ordinary tests use embedded in-memory H2 with `create-drop`. The application disables Open EntityManager in View. The completed `add-room-booking` change defines the P1 baseline for `room-booking` and is awaiting archive. The P2 delta adds concurrency requirements under the same capability path. [P2 spec delta](specs/room-booking/spec.md)

## Goals / Non-Goals

- Keep the capacity decision and booking insert in one short transaction, scoped to one nightly inventory row.
- Preserve validated request and response records, the existing database schema, and the read paths for bookings and nightly availability.
- Limit this design to creating bookings. Idempotency, cancellation, receipts, and historical data repair are outside P2.

## Decisions

### Database concurrency approach

| Approach | Trade-off in this application |
| --- | --- |
| Atomic conditional update | Selected. The existing persisted `available_rooms` makes the capacity condition and relative decrement expressible in one statement. The affected-row count reports the outcome. The schema needs no version column. |
| Pessimistic row lock | `PESSIMISTIC_WRITE` could safely serialize the existing read-check-write flow. It would acquire a lock before checking capacity in Java and hold it through the entity update and booking insert. The conditional update combines the guarded read and write in the database and keeps the lock acquisition at the reservation step. |
| Optimistic locking with `@Version` | A version check detects conflicting writes. With 50 competing requests, conflicting transactions would need to roll back and retry with fresh inventory before they could determine whether capacity remains. This adds a column and transaction retry behavior to the busiest path. |

The database receives a single primary-key update with these semantics. Use a Spring Data JPA modifying query against the mapped entity and bind the parameters.

```sql
UPDATE nightly_room_inventory
SET available_rooms = available_rooms - :roomCount
WHERE id = :inventoryId
  AND available_rooms >= :roomCount
```

At H2's `READ_COMMITTED` isolation, writes to the same row contend at the database. The update uses the row value that can be written after earlier contenders commit or roll back. A committed decrement lowers capacity for the next contender. A rolled-back decrement leaves those rooms available. Each successful transaction adds the same quantity to the committed booking total that it subtracts from availability, and the predicate prevents negative availability. Distinct inventory rows have independent capacity. Each JVM uses the same database rule. [H2 concurrent connections and locking](https://h2database.github.io/html/features.html#multiple_connections)

### Transaction sequence and JPA state

1. Keep the existing Bean Validation, including the positive `roomCount` requirement. In the Spring-managed `BookingService.create` transaction, resolve the inventory's UUID with a scalar query scoped to the requested guest house, room type, and stay date. A missing scoped UUID returns the existing `404 NIGHTLY_INVENTORY_NOT_FOUND`.
2. Apply the conditional decrement as the booking path's only availability write. One affected row means capacity is reserved in this transaction. Zero affected rows after the successful scoped lookup means `409 INSUFFICIENT_CAPACITY`, since P1 and P2 have no inventory deletion or reassignment path. Any other row count violates the primary-key invariant and fails the transaction. An exception from the database propagates separately from affected-row handling.
3. Run the modifying query before loading a managed inventory entity for this booking. Flush pending changes before the bulk statement and clear the persistence context after it with `flushAutomatically` and `clearAutomatically` so managed instances cannot supply or later overwrite stale availability. Load inventory by the resolved UUID after a successful decrement and use its associations to build the existing booking and response. Remove the entity decrement method once its booking caller uses the query. [Spring Data JPA modifying queries](https://docs.spring.io/spring-data/jpa/reference/3.5/jpa/query-methods.html#jpa.modifying-queries)
4. Save and flush the booking within that same transaction. The request succeeds only after the transaction interceptor commits on return to the controller. A lookup, insert, flush, or commit failure that aborts the transaction rolls back the decrement and any booking write. Request parsing happens before the transaction, and the transactional work consists of database access and response mapping.

Keep the unique key on `(room_type_id, stay_date)`, the range check `0 <= available_rooms <= total_rooms`, positive total and booking counts, and the existing foreign keys. The SQL predicate is the booking capacity check. The database constraints protect the stored rows independently.

### Contention and API errors

- Use H2 `READ_COMMITTED` and a finite `LOCK_TIMEOUT` on application connections. Start with 10 seconds as a configurable lock-wait budget and use a shorter override for the forced-timeout test. Keep each request's write transaction to one inventory so ordinary contenders can complete within the budget. [H2 lock timeout setting](https://h2database.github.io/html/commands.html#set_lock_timeout)
- Propagate lock timeouts, deadlocks, connection failures, and unexpected persistence errors through rollback and `ApiExceptionHandler`. Retain `500 INTERNAL_ERROR` for these infrastructure failures, `409 INSUFFICIENT_CAPACITY` for a zero-row reservation, and P1 `409 RESOURCE_CONFLICT` for translated integrity conflicts. No automatic transaction retries are planned in P2.
- Preserve the common JSON envelope (`timestamp`, `status`, `code`, `message`, `path`, `fieldErrors`), existing business validation and resource codes, and the `Asia/Kolkata` `Clock`. Use generic API error messages and keep personal data out of diagnostics.

### H2 connection modes and test design

- Normal local startup continues to use the current embedded file URL. For shared-instance operation, one H2 TCP server owns the database and every JVM uses the same `spring.datasource.url` and database name. Use separate HTTP ports and initialize the schema once before enabling multiple writers. Separate embedded URLs open separate databases or contend for the database file. [H2 client/server and in-memory modes](https://h2database.github.io/html/features.html#multiple_connections)
- For the shared-instance test, create a uniquely named in-memory database in the test JVM, keep an anchor connection open, and start H2 TCP in that JVM on a test-local ephemeral port. Launch two Java 21 application processes with distinct HTTP ports and the same `jdbc:h2:tcp://localhost:<port>/mem:<test-db>` URL. Bootstrap the schema once, then validate it on the second instance. Keep per-instance `create-drop` away from the shared database. Use the existing embedded in-memory test setup for single-instance coverage. [H2 in-memory databases](https://h2database.github.io/html/features.html#in_memory_databases)
- Commit fixtures before releasing the requests. Run one task per request with an `ExecutorService` sized so all workers can reach a ready latch. Release them from one start latch. Call the HTTP endpoints, using full Spring MVC requests for embedded coverage and real HTTP for the two JVMs. Run these tests outside a surrounding test transaction with multiple database connections and the real repositories. Bound worker readiness, request completion, startup, and shutdown. Cancel unfinished futures and release executor, application processes, database connections, and H2 server in teardown, including on failures.
- Compare each scenario's HTTP results with a fresh database read scoped to the inventory UUID. Verify booking row count, `SUM(room_count)`, booking identifiers and quantities against the successful responses, and `total_rooms` minus the booked quantity against `available_rooms`. Check public `remainingRooms` as well. For rollback, add a test-only check constraint that rejects inserts for the fixture inventory, submit a valid HTTP request, verify no lasting write, remove the constraint in teardown, and show those rooms can be booked. For timeout, hold the inventory row in a separate JDBC transaction while a valid HTTP request waits and verify the server error and unchanged state.

## Technical Assumptions

- Both sales channels use the same booking write path and H2 database. Each booking targets one existing inventory row. Room types, inventory scope, and capacity cannot be changed or deleted through the P1/P2 API.
- The capacity invariant starts from a consistent database. Availability lookups report committed stock at the time of the read. The booking response outcome is authoritative for the requested quantity.
- The multi-JVM integration test can start local child JVMs and bind loopback ports. The database is isolated from development data and uses synthetic devotee details.

## Risks / Trade-offs

- Heavy traffic on one inventory serializes updates to that row. Keep the transaction short, bound lock waits, and verify the required burst in both the embedded and shared-database configurations.
- A state-changing bulk query bypasses JPA dirty checking. Use the flush-and-clear sequence and retain one inventory write path for bookings.
- Historical P1 concurrency may already have caused counter drift, and a live P1 writer could reintroduce it during a rolling upgrade. Check existing data and switch all writers together.

## Migration Plan

1. Archive P1 before archiving P2 so the P1 `room-booking` capability and its purpose are established before adding the P2 requirements.
2. For an existing deployment, quiesce all P1 booking writers. Verify each inventory's `available_rooms + SUM(room_count) = total_rooms`, using zero for inventories with no bookings. Investigate discrepancies before enabling sales under P2. Existing consistent P1 rows work with the conditional update, so the change needs no application schema or data migration.
3. Switch all writers to P2 before reopening booking traffic. In shared H2 mode, point every writer at the same TCP datasource and use schema validation after initialization. If rollback to P1 is required, keep concurrent booking traffic suspended because P1 lacks the capacity guard.
