# Design

## Context

`BookingController.create` validates `BookingRequest`, invokes `BookingService.create`, and returns `201` with a `BookingResponse`. P1 stores the booked quantity and trimmed devotee name and phone. P2 uses a single transaction to resolve the scoped inventory, run the conditional decrement, and save the booking. The inventory repository clears the JPA persistence context after the bulk decrement. A second request currently runs that operation again because the API has no durable way to recognize retries. See the [proposal](proposal.md) and [room-booking delta](specs/room-booking/spec.md).

`ApiExceptionHandler` already formats validation, business, persistence, and server errors using `ApiErrorResponse`. Local development uses embedded file-backed H2. The P2 shared-database fixture uses separate JVMs against one in-memory H2 database over TCP. Both configurations use a finite H2 lock wait.

## Goals / Non-Goals

- Persist one replayable successful result per logical booking, irrespective of which application instance received the request.
- Preserve the P2 conditional update and the existing booking payload and response fields. The new required header applies only to booking creation.
- Limit this design to P3. Cancellation, receipts, external coordination, and retention automation are outside scope.

## Decisions

### Key contract and request identity

- Require one case-sensitive `Idempotency-Key` value matching `[A-Za-z0-9._~-]{1,128}`. Reject repeated header fields and comma-joined values. Route all header validation failures through `ApiExceptionHandler` as `400 VALIDATION_ERROR`, with a field error for `Idempotency-Key`. Keep request-body Bean Validation ahead of key persistence, including on replay. Use a client-generated UUID as the documented example. Clients generate and retain the key before the first send, including through reconnects.
- Use one key namespace for the booking POST across guest houses. Include `guestHouseId` from the path in the request identity so a key used against another house conflicts. The key is an opaque client value independent of the submitted name, phone, and request fingerprint.
- Fingerprint a fixed-order UTF-8 JSON array of typed fields using a dedicated compact serialization with stable JSON escaping. In order, use a stable marker `booking-v1`, canonical guest-house UUID, canonical room-type UUID, ISO local stay date, integer room count, devotee name, and devotee phone. Apply the same `String.trim()` normalization as `Booking` to the last two fields. Preserve their case, internal spaces, punctuation, and phone leading zeroes. Use Java `MessageDigest` with `SHA-256` and store the lowercase hexadecimal digest. A serialization fixture should pin the format so application upgrades and differently configured JVMs compare the same business request identically. [Java 21 MessageDigest](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/security/MessageDigest.html)

### Persistence and response

| Approach | Trade-off |
| --- | --- |
| Unique key in `room_bookings` | Avoids a new table. To claim before reservation, booking creation would need to insert a provisional booking early in the transaction. It would also add fingerprint and response fields to the booking entity and need to accommodate existing P1/P2 bookings without keys. |
| Separate idempotency record | Selected. A small insert acquires the key before the P2 reservation runs. Booking rows retain their existing shape, and the stored response can be replayed independently of the inventory and of booking lookup. The additional table and write share the booking transaction. |

Add one `booking_idempotency` table under the booking module. Use `idempotency_key` as the case-sensitive primary key and sole unique index involved in the claim insert. Store a 64-character fingerprint, creation time from the injected `Clock` as an instant, and a booking UUID foreign key, response status, and JSON response body. The booking reference, status, and body are initially null in the uncommitted claim and are completed together before commit. Enforce the all-null or all-present shape and the booking foreign key. Use the existing Hibernate schema management for the new mapping.

Serialize the existing `BookingResponse` once with the configured JSON mapper and store only that successful response body and its status. Return the snapshot with `application/json` on both first success and replay so the same booking ID and JSON are returned. The snapshot duplicates the name and phone already returned by the API to preserve the original response. Store no raw request, request headers, debug fields, or error response snapshots. Retain the record while its booking is retained. Keep keys, fingerprints, body values, and raw database messages that can contain them out of diagnostics.

### Claim, book, and replay

1. Use a nontransactional booking POST coordinator that validates the key and calculates the fingerprint before the write transaction. Call a public transactional method on a separate Spring-managed bean. The coordinator receives the result or exception after that transaction completes.
2. Inside the write transaction, issue a plain parameterized `INSERT` for the claim, using `JdbcTemplate` backed by the same datasource and `JpaTransactionManager` as the booking repositories. The insert reaches H2 before any inventory update. The primary key arbitrates duplicate attempts at `READ_COMMITTED`. Catch the duplicate only around this insert and only for the H2 unique-key violation (`23505`) on the claim statement whose sole unique key is `idempotency_key`. Translate it to an internal unchecked exception so the attempt rolls back before any replay lookup. Let integrity violations from booking persistence, completion, or commit follow existing error handling. [Spring Framework 6.2 JpaTransactionManager](https://docs.spring.io/spring-framework/docs/6.2.8/javadoc-api/org/springframework/orm/jpa/JpaTransactionManager.html)
3. After a successful insert, call the existing `BookingService.create` with its normal `REQUIRED` propagation so it joins the claim transaction. Reuse the P2 scoped lookup and guarded decrement. Complete the idempotency row after the P2 update and booking save, using its key to load or update it after the persistence context has been cleared. A missing claim or failed snapshot write is a transaction failure. Convert checked serialization failures to unchecked failures so that the claim, inventory update, and booking roll back together. Return the stored status and body to the controller only after commit.
4. On a duplicate-claim signal, have the coordinator invoke a public read-only method through the transactional proxy after the failed write has rolled back. Read the committed record by key in that fresh transaction and compare fingerprints. A match returns the stored status and JSON directly without invoking `BookingService.create`. A mismatch returns `409 IDEMPOTENCY_CONFLICT` with no stored details. A missing or incomplete record at this point is an invariant error with the existing `500 INTERNAL_ERROR` response. Keep the replay path to one read and leave the failed transaction closed.

When simultaneous requests attempt the same key, one insert claims it and the other inserts contend on the same database key. If the holder commits, the other inserts detect the duplicate, then read the winner's complete response after rolling back. If the holder rolls back, a waiting insert can acquire the key and proceed. The booking transaction only reaches inventory after obtaining the key, so duplicate contenders cannot reserve rooms twice. Different keys still contend on P2's inventory row whenever they target the same room type and night.

### Rejections and timeouts

| Outcome | API and stored state |
| --- | --- |
| Invalid header or request body | Existing `400` JSON validation behavior. There is no claim. |
| New key rejected by P1/P2 rules | Preserve `404 NIGHTLY_INVENTORY_NOT_FOUND` and `409 INSUFFICIENT_CAPACITY`. The claim rolls back and the client can retry the same logical request with the same key. |
| Claim remains blocked past the lock limit | Use the configured H2 per-connection lock wait (currently 10 seconds). Translate an H2 lock timeout on the claim statement to `503 IDEMPOTENCY_RETRY_LATER` after rollback. The client can retry with backoff and the same key. No result is cached for that timeout. |
| Booking or storage operation fails | The existing centralized handling maps the error to an integrity conflict or server error. Any uncommitted claim and booking changes roll back. A client uncertain about the outcome can retry with its original key. |
| Commit succeeded before the response was lost | The retry replays the stored response, even if available rooms have reached zero since the original booking. |

Use the H2 claim statement's timeout error code (`50200`) and its exception cause, rather than parsing SQL error text. A claim timeout does not establish which transaction holds the lock. Reserve the `503` code for that operation and keep P2 inventory lock timeouts as `500 INTERNAL_ERROR`. There are no automatic application retries or separately committed in-progress records. [H2 lock timeout setting](https://h2database.github.io/html/commands.html#set_lock_timeout)

## Technical Assumptions

- All booking writers connect to one shared database in multi-instance mode and use the same key validation and fingerprint rules. The app remains a modular monolith.
- A key identifies a successful logical booking for the lifetime of its stored record. A failed or rejected write attempt leaves its key free. Existing P1 and P2 bookings remain retrievable by ID and have no historical key/response mapping.
- The current booking endpoint supplies no caller identity for per-client key scoping. The key identifies a retry in the booking-wide namespace, and request comparison uses valid normalized fields and current P1 validation rules.

## Risks / Trade-offs

- **Clients that generate a new key after losing a response can create a second booking.** Document when to create and persist keys, and distinguish retries from new bookings in the API example.
- **Waiting duplicates hold database connections.** Keep claim and booking work short, retain finite lock and request waits, and exercise both 50-request cases and a forced claim timeout. A durable in-progress status would require recovery and cleanup beyond P3.
- **Replays need a stable body and data retention.** Store just the existing successful response fields, use the recorded status and JSON body, and avoid a time-to-live that could make a late retry book again during P3.

## Migration Plan

1. The completed `add-room-booking` and `prevent-double-booking` changes define the current `room-booking` baseline. Archive them in order before archiving P3 so the P1 requirements amended by this delta are in the main spec.
2. Prepare clients to persist and send the new header. Resolve ambiguous in-flight submissions made under P1/P2 before migrating their retries, since they have no P3 key record.
3. Pause booking traffic while switching all writers. Initialize the additive table once using the existing Hibernate schema initialization process and start the other instances with schema validation against that same database. Enable traffic after the writers and clients have switched. Preserve successful P3 records if rolling back, and keep booking traffic suspended while an older writer is active and P3 retries can still arrive.
