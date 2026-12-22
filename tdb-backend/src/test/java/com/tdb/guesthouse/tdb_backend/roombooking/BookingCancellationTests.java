package com.tdb.guesthouse.tdb_backend.roombooking;

import static com.tdb.guesthouse.tdb_backend.roombooking.CancellationTestClock.BEFORE_CHECK_IN;
import static com.tdb.guesthouse.tdb_backend.roombooking.CancellationTestClock.CHECK_IN;
import static com.tdb.guesthouse.tdb_backend.roombooking.CancellationTestClock.STAY_DATE;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertAvailability;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertCancellationBurst;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertCompletedKeys;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.book;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.cancel;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createHouse;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createNight;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createRoomType;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.mockMvcExchange;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.sendTogether;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Exchange;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Night;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Reply;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:cancellation-tests;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@Import(CancellationTestClock.Config.class)
@Timeout(75)
class BookingCancellationTests {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private ObjectMapper json;

	@Autowired
	private CancellationTestClock clock;

	private Exchange exchange;

	@BeforeEach
	void setUp() {
		clock.set(BEFORE_CHECK_IN);
		exchange = mockMvcExchange(mvc);
	}

	@Test
	void cancellingTwoRoomsOnASoldOutNightRestoresExactlyTwoRooms() throws Exception {
		Night night = inventory(2);
		Reply creation = book(exchange, night, 2);
		UUID bookingId = bookingId(creation);
		String receiptNumber = creation.body().path("receiptNumber").asText();
		assertTrue(receiptNumber.matches("GH[0-9]{8}/[0-9]{4}-[0-9]{2}/[0-9]{6}"));
		UUID houseId = UUID.fromString(creation.body().path("guestHouseId").asText());
		Night other = createNight(exchange, houseId, night.typeId(), night.date().plusDays(1), 3);
		assertAvailability(exchange, night, 0);
		Reply confirmed = get(bookingId);
		assertEquals("CONFIRMED", confirmed.body().path("status").asText());
		assertTrue(confirmed.body().path("cancelledAt").isNull());
		assertEquals(receiptNumber, confirmed.body().path("receiptNumber").asText());
		creation.body().fields().forEachRemaining(field -> assertEquals(field.getValue(), confirmed.body().get(field.getKey())));

		Reply cancelled = cancel(exchange, bookingId);
		assertCancelled(cancelled, bookingId, BEFORE_CHECK_IN);
		assertEquals(receiptNumber, cancelled.body().path("receiptNumber").asText());
		assertEquals(2, cancelled.body().path("roomCount").asInt());
		assertEquals(cancelled, get(bookingId));
		Reply laterBooking = book(exchange, night, 1);
		assertEquals(receiptNumber.substring(0, receiptNumber.lastIndexOf('/') + 1) + "000002",
				laterBooking.body().path("receiptNumber").asText());
		assertEquals(receiptNumber, get(bookingId).body().path("receiptNumber").asText());
		assertAvailability(exchange, other, 3);
		assertState(night, bookingId, "CANCELLED", BEFORE_CHECK_IN, 1);
		assertEquals(2, historicalRows(night));
		System.out.println("Sold-out cancellation -- HTTP 200, 1 cancelled booking, next receipt preserved, 1 remaining");
	}

	@ParameterizedTest
	@ValueSource(longs = { 0, 1 })
	void cutoffRejectsCancellationAtAndAfterCheckIn(long secondsAfterCheckIn) throws Exception {
		Night night = inventory(2);
		UUID bookingId = bookingId(book(exchange, night, 2));
		clock.set(CHECK_IN.plusSeconds(secondsAfterCheckIn));

		assertError(cancel(exchange, bookingId), 409, "CANCELLATION_WINDOW_CLOSED");
		assertState(night, bookingId, "CONFIRMED", null, 0);
		System.out.printf("Cancellation %d seconds after check-in -- HTTP 409, booking confirmed, 0 rooms restored%n",
				secondsAfterCheckIn);
	}

	@Test
	void oneNanosecondBeforeCheckInIsEligible() throws Exception {
		Night night = inventory(2);
		UUID bookingId = bookingId(book(exchange, night, 2));
		Instant now = CHECK_IN.minusNanos(1);
		clock.set(now);
		Instant storedTime = now.truncatedTo(ChronoUnit.MICROS);

		assertCancelled(cancel(exchange, bookingId), bookingId, storedTime);
		assertState(night, bookingId, "CANCELLED", storedTime, 2);
	}

	@Test
	void repeatsBeforeAtAndAfterCheckInPreserveTheFirstResult() throws Exception {
		Night night = inventory(2);
		UUID bookingId = bookingId(book(exchange, night, 2));
		Reply first = cancel(exchange, bookingId);
		assertCancelled(first, bookingId, BEFORE_CHECK_IN);
		for (Instant retryTime : List.of(BEFORE_CHECK_IN.plusSeconds(1), CHECK_IN, CHECK_IN.plusSeconds(1))) {
			clock.set(retryTime);
			assertEquals(first, cancel(exchange, bookingId));
			assertState(night, bookingId, "CANCELLED", BEFORE_CHECK_IN, 2);
		}
	}

	@Test
	void unknownAndMalformedBookingIdsUseTheExistingErrors() throws Exception {
		assertError(cancel(exchange, UUID.randomUUID()), 404, "BOOKING_NOT_FOUND");
		assertError(exchange.send("POST", "/api/v1/bookings/not-a-uuid/cancel", "", null), 400, "MALFORMED_REQUEST");
	}

	@Test
	void inventoryWriteFailureRollsBackCancellation() throws Exception {
		assertConstraintRollback("nightly_room_inventory", "available_rooms = 0");
	}

	@Test
	void bookingWriteFailureRollsBackTheInventoryIncrease() throws Exception {
		assertConstraintRollback("room_bookings", "status = 'CONFIRMED'");
	}

	private void assertConstraintRollback(String table, String rejectCancellation) throws Exception {
		Night night = inventory(2);
		UUID bookingId = bookingId(book(exchange, night, 2));
		UUID target = table.equals("room_bookings") ? bookingId : night.inventoryId();
		String constraint = "reject_cancel_" + target.toString().replace("-", "");
		jdbc.execute("alter table " + table + " add constraint " + constraint
				+ " check (id <> UUID '" + target + "' or " + rejectCancellation + ")");
		try {
			assertError(cancel(exchange, bookingId), 409, "RESOURCE_CONFLICT");
			assertState(night, bookingId, "CONFIRMED", null, 0);
		} finally {
			jdbc.execute("alter table " + table + " drop constraint " + constraint);
		}
		assertCancelled(cancel(exchange, bookingId), bookingId, BEFORE_CHECK_IN);
		assertState(night, bookingId, "CANCELLED", BEFORE_CHECK_IN, 2);
	}

	@Test
	void fiftyConcurrentCancellationsRestoreTwoRoomsOnlyOnce() throws Exception {
		Night night = inventory(10);
		UUID bookingId = bookingId(book(exchange, night, 2));
		assertAvailability(exchange, night, 8);
		List<Reply> replies = sendTogether(IntStream.range(0, 50)
				.<Callable<Reply>>mapToObj(index -> () -> cancel(exchange, bookingId)).toList());
		assertCancellationBurst("Single instance", replies, jdbc, night, bookingId, 50, exchange);
	}

	@Test
	void cutoffIsEvaluatedAfterAcquiringTheBookingLock() throws Exception {
		Night night = inventory(2);
		UUID bookingId = bookingId(book(exchange, night, 2));
		try (Connection holder = dataSource.getConnection()) {
			holder.setAutoCommit(false);
			int sessionId;
			try (var statement = holder.createStatement(); var rows = statement.executeQuery("select session_id()")) {
				assertTrue(rows.next());
				sessionId = rows.getInt(1);
			}
			try (var lock = holder.prepareStatement("select id from room_bookings where id = ? for update")) {
				lock.setObject(1, bookingId);
				try (var rows = lock.executeQuery()) {
					assertTrue(rows.next());
				}
				var pending = new FutureTask<>(() -> cancel(exchange, bookingId));
				Thread worker = Thread.startVirtualThread(pending);
				try {
					awaitBlockedSession(sessionId);
					clock.set(CHECK_IN);
					holder.commit();
					assertError(pending.get(5, TimeUnit.SECONDS), 409, "CANCELLATION_WINDOW_CLOSED");
				} finally {
					try {
						holder.rollback();
					} finally {
						pending.cancel(true);
						assertTrue(worker.join(Duration.ofSeconds(5)), "Cancellation worker did not terminate");
					}
				}
			}
		}
		assertState(night, bookingId, "CONFIRMED", null, 0);
	}

	@Test
	void bookingAndCancellationConcurrentlyPreserveTheInventoryBalance() throws Exception {
		Night night = inventory(5);
		UUID cancelledId = bookingId(book(exchange, night, 2));
		assertAvailability(exchange, night, 3);
		List<Reply> replies = sendTogether(List.of(() -> cancel(exchange, cancelledId), () -> book(exchange, night, 1)));
		assertCancelled(replies.getFirst(), cancelledId, BEFORE_CHECK_IN);
		UUID confirmedId = bookingId(replies.getLast());
		assertState(night, cancelledId, "CANCELLED", BEFORE_CHECK_IN, 4);
		assertState(night, confirmedId, "CONFIRMED", null, 4);
		assertEquals(2, historicalRows(night));
		assertEquals(1, jdbc.queryForObject("""
				select sum(room_count) from room_bookings where nightly_inventory_id = ? and status = 'CONFIRMED'
				""", Integer.class, night.inventoryId()));
	}

	@Test
	void creationReplayAfterCancellationReturnsTheOriginalSnapshot() throws Exception {
		Night night = inventory(2);
		String key = UUID.randomUUID().toString();
		byte[] payload = json.writeValueAsBytes(
				new BookingRequest(night.typeId(), night.date(), 2, "Test Devotee", "0123456789"));
		byte[] original = createBooking(night, key, payload);
		UUID bookingId = UUID.fromString(json.readTree(original).path("bookingId").asText());
		assertCancelled(cancel(exchange, bookingId), bookingId, BEFORE_CHECK_IN);

		assertArrayEquals(original, createBooking(night, key, payload));
		assertState(night, bookingId, "CANCELLED", BEFORE_CHECK_IN, 2);
		assertEquals(1, historicalRows(night));
		assertCompletedKeys(jdbc, night, 1);
		assertEquals(bookingId, jdbc.queryForObject("select booking_id from booking_idempotency where idempotency_key = ?",
				UUID.class, key));
	}

	private void awaitBlockedSession(int sessionId) {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (System.nanoTime() - deadline < 0) {
			if (jdbc.queryForObject("select count(*) from information_schema.sessions where blocker_id = ?",
					Integer.class, sessionId) > 0) {
				return;
			}
			LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
		}
		fail("The cancellation request did not block on the booking row");
	}

	private Night inventory(int rooms) throws Exception {
		UUID houseId = createHouse(exchange);
		return createNight(exchange, houseId, createRoomType(exchange, houseId, "Standard"), STAY_DATE, rooms);
	}

	private byte[] createBooking(Night night, String key, byte[] payload) throws Exception {
		return mvc.perform(post(night.bookingPath()).contentType(MediaType.APPLICATION_JSON)
				.header("Idempotency-Key", key).content(payload)).andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsByteArray();
	}

	private UUID bookingId(Reply creation) {
		assertEquals(201, creation.status());
		return UUID.fromString(creation.body().path("bookingId").asText());
	}

	private Reply get(UUID bookingId) throws Exception {
		Reply reply = exchange.send("GET", "/api/v1/bookings/" + bookingId, "", null);
		assertEquals(200, reply.status());
		return reply;
	}

	private void assertCancelled(Reply reply, UUID bookingId, Instant at) {
		assertEquals(200, reply.status());
		assertEquals(bookingId.toString(), reply.body().path("bookingId").asText());
		assertEquals("CANCELLED", reply.body().path("status").asText());
		assertEquals(at, OffsetDateTime.parse(reply.body().path("cancelledAt").asText()).toInstant());
	}

	private void assertError(Reply reply, int status, String code) {
		assertEquals(status, reply.status());
		assertEquals(status, reply.body().path("status").asInt());
		assertEquals(code, reply.body().path("code").asText());
		assertTrue(reply.body().path("timestamp").isTextual());
		assertTrue(reply.body().path("message").isTextual());
		assertTrue(reply.body().path("path").asText().endsWith("/cancel"));
		assertTrue(reply.body().path("fieldErrors").isArray());
	}

	private void assertState(Night night, UUID bookingId, String status, Instant timestamp, int available) throws Exception {
		Reply current = get(bookingId);
		assertEquals(status, current.body().path("status").asText());
		assertEquals(status, jdbc.queryForObject("select status from room_bookings where id = ?", String.class, bookingId));
		OffsetDateTime stored = jdbc.queryForObject("select cancelled_at from room_bookings where id = ?",
				OffsetDateTime.class, bookingId);
		if (timestamp == null) {
			assertNull(stored);
			assertTrue(current.body().path("cancelledAt").isNull());
		} else {
			assertEquals(timestamp, stored.toInstant());
			assertEquals(timestamp, OffsetDateTime.parse(current.body().path("cancelledAt").asText()).toInstant());
		}
		assertAvailability(exchange, night, available);
		assertEquals(available, jdbc.queryForObject("select available_rooms from nightly_room_inventory where id = ?",
				Integer.class, night.inventoryId()));
	}

	private int historicalRows(Night night) {
		return jdbc.queryForObject("select count(*) from room_bookings where nightly_inventory_id = ?",
				Integer.class, night.inventoryId());
	}
}
