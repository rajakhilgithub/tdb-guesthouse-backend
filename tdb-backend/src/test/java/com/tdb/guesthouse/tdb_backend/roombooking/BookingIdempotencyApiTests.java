package com.tdb.guesthouse.tdb_backend.roombooking;

import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertAvailability;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertCompletedKeys;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertDatabase;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.book;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createHouse;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createNight;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createRoomType;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.mockMvcExchange;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Exchange;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Night;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Reply;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;

@SpringBootTest
@AutoConfigureMockMvc
class BookingIdempotencyApiTests {

	private static final LocalDate STAY_DATE = LocalDate.of(2027, 5, 3);
	private static final String NAME = "Test Devotee";
	private static final String PHONE = "0123456789";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper json;

	@Autowired
	private Clock clock;

	private Exchange exchange;

	@BeforeEach
	void setUpExchange() {
		exchange = mockMvcExchange(mvc);
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 2 })
	void identicalSequentialRequestsReplayTheOriginalStatusAndBody(int quantity) throws Exception {
		Night night = inventory(10);
		String key = UUID.randomUUID().toString();
		String body = json.writeValueAsString(booking(night, quantity));
		var first = submit(night.bookingPath(), body, key).andExpect(status().isCreated()).andReturn().getResponse();
		var retry = submit(night.bookingPath(), body, key).andExpect(status().isCreated()).andReturn().getResponse();

		assertArrayEquals(first.getContentAsByteArray(), retry.getContentAsByteArray());
		var booking = json.readTree(first.getContentAsByteArray());
		UUID bookingId = UUID.fromString(booking.path("bookingId").asText());
		assertEquals(quantity, booking.path("roomCount").asInt());
		assertTrue(booking.path("receiptNumber").isTextual());
		assertEquals(bookingId, jdbc.queryForObject("select booking_id from booking_idempotency where idempotency_key = ?",
				UUID.class, key));
		assertEquals(first.getContentAsString(), jdbc.queryForObject(
				"select response_body from booking_idempotency where idempotency_key = ?", String.class, key));
		assertDatabase(jdbc, night, Map.of(bookingId, quantity), 10 - quantity);
		assertCompletedKeys(jdbc, night, 1);
		assertAvailability(exchange, night, 10 - quantity);
		System.out.printf("Sequential same-key retry of %d rooms -- 2 HTTP 201 responses, 1 booking, %d remaining%n",
				quantity, 10 - quantity);
	}

	@Test
	void retryReplaysWhenTheOriginalBookingUsedAllRooms() throws Exception {
		Night night = inventory(1);
		String key = UUID.randomUUID().toString();
		Reply original = book(exchange, night, 1, key);
		assertEquals(201, original.status());
		assertAvailability(exchange, night, 0);

		Reply retry = book(exchange, night, 1, key);
		assertEquals(original, retry);
		assertDatabase(jdbc, night, Map.of(bookingId(retry), 1), 0);
		assertCompletedKeys(jdbc, night, 1);
	}

	@Test
	void reorderedJsonAndTrimmedDevoteeFieldsReplayTheBooking() throws Exception {
		Night night = inventory(10);
		String key = UUID.randomUUID().toString();
		Reply original = book(exchange, night, 1, key);
		assertEquals(201, original.status());
		String retryBody = """
				{
				  "devoteePhone": " 0123456789 ",
				  "devoteeName": " Test Devotee ",
				  "roomCount": 1, "stayDate": "%s", "roomTypeId": "%s"
				}
				""".formatted(night.date(), night.typeId());
		assertEquals(original, exchange.send("POST", night.bookingPath(), retryBody, key));
		assertDatabase(jdbc, night, Map.of(bookingId(original), 1), 9);
		assertCompletedKeys(jdbc, night, 1);
	}

	@Test
	void changedBusinessFieldsOrGuestHouseConflictAndKeepTheOriginalSnapshot() throws Exception {
		Night night = inventory(10);
		Night otherHouse = inventory(10);
		String key = UUID.randomUUID().toString();
		Reply original = book(exchange, night, 1, key);
		assertEquals(201, original.status());

		for (BookingRequest changed : List.of(booking(night, 2),
				new BookingRequest(night.typeId(), night.date(), 1, "Different Devotee", PHONE),
				new BookingRequest(night.typeId(), night.date(), 1, NAME, "9876543210"),
				new BookingRequest(otherHouse.typeId(), night.date(), 1, NAME, PHONE),
				new BookingRequest(night.typeId(), night.date().plusDays(1), 1, NAME, PHONE))) {
			assertConflict(night.bookingPath(), changed, key);
		}
		assertConflict(otherHouse.bookingPath(), booking(night, 1), key);
		assertEquals(original, book(exchange, night, 1, key));
		assertDatabase(jdbc, night, Map.of(bookingId(original), 1), 9);
		assertDatabase(jdbc, otherHouse, Map.of(), 10);
		assertCompletedKeys(jdbc, night, 1);
		assertCompletedKeys(jdbc, otherHouse, 0);
	}

	@Test
	void differentCaseSensitiveKeysAllowIndependentBookingsWithIdenticalDetails() throws Exception {
		Night night = inventory(10);
		String keyPrefix = UUID.randomUUID().toString();
		Reply first = book(exchange, night, 2, keyPrefix + "-A");
		Reply second = book(exchange, night, 2, keyPrefix + "-a");

		assertEquals(201, first.status());
		assertEquals(201, second.status());
		assertNotEquals(bookingId(first), bookingId(second));
		assertDatabase(jdbc, night, Map.of(bookingId(first), 2, bookingId(second), 2), 6);
		assertCompletedKeys(jdbc, night, 2);
	}

	@Test
	void invalidKeysUseTheValidationEnvelopeAndDoNotWrite() throws Exception {
		Night night = inventory(10);
		String body = json.writeValueAsString(booking(night, 1));
		int existingRecords = jdbc.queryForObject("select count(*) from booking_idempotency", Integer.class);
		List<List<String>> invalidKeys = List.of(List.of(), List.of(""), List.of("  "), List.of("a".repeat(129)),
				List.of("bad/key"), List.of("first,second"), List.of("first", "second"));
		for (List<String> keys : invalidKeys) {
			submit(night.bookingPath(), body, keys.toArray(String[]::new))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.status").value(400))
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(jsonPath("$.path").value(night.bookingPath()))
					.andExpect(jsonPath("$.fieldErrors[0].field").value("Idempotency-Key"));
		}
		assertDatabase(jdbc, night, Map.of(), 10);
		assertEquals(existingRecords, jdbc.queryForObject("select count(*) from booking_idempotency", Integer.class));
	}

	@Test
	void bookingRejectionsRollBackTheClaimAndTheSameRequestCanSucceedAfterSetup() throws Exception {
		UUID house = createHouse(exchange);
		UUID type = createRoomType(exchange, house, "Standard");
		String path = "/api/v1/guest-houses/" + house + "/bookings";
		String key = UUID.randomUUID().toString();
		String body = json.writeValueAsString(new BookingRequest(type, STAY_DATE, 2, NAME, PHONE));
		submit(path, body, key).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NIGHTLY_INVENTORY_NOT_FOUND"));
		assertKeyMissing(key);

		Night night = createNight(exchange, house, type, STAY_DATE, 10);
		String excessKey = UUID.randomUUID().toString();
		submit(path, json.writeValueAsString(booking(night, 11)), excessKey).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_CAPACITY"));
		assertKeyMissing(excessKey);
		assertDatabase(jdbc, night, Map.of(), 10);

		Reply booking = exchange.send("POST", path, body, key);
		assertEquals(201, booking.status());
		assertDatabase(jdbc, night, Map.of(bookingId(booking), 2), 8);
		assertCompletedKeys(jdbc, night, 1);
	}

	@Test
	void snapshotFailureRollsBackBookingInventoryAndReceiptAllocation() throws Exception {
		Night night = inventory(2);
		String key = UUID.randomUUID().toString();
		String constraint = "reject_snapshot_" + key.replace("-", "");
		UUID guestHouseId = jdbc.queryForObject("""
				SELECT guest_house_id FROM room_types WHERE id = ?
				""", UUID.class, night.typeId());
		LocalDate businessDate = LocalDate.now(clock);
		int financialYearStart = businessDate.getMonthValue() >= 4
				? businessDate.getYear() : businessDate.getYear() - 1;
		String sqlLiteralKey = key.replace("'", "''");
		jdbc.execute("ALTER TABLE booking_idempotency ADD CONSTRAINT " + constraint
				+ " CHECK (idempotency_key <> '" + sqlLiteralKey + "' OR response_body IS NULL)");
		try {
			submit(night.bookingPath(), json.writeValueAsString(booking(night, 1)), key)
					.andExpect(status().isConflict());
		} finally {
			jdbc.execute("ALTER TABLE booking_idempotency DROP CONSTRAINT " + constraint);
		}

		assertKeyMissing(key);
		assertDatabase(jdbc, night, Map.of(), 2);
		assertEquals(0, jdbc.queryForObject("""
				SELECT COUNT(*) FROM receipt_counters
				WHERE guest_house_id = ? AND financial_year_start = ?
				""", Integer.class, guestHouseId, financialYearStart));

		Reply retry = exchange.send("POST", night.bookingPath(),
				json.writeValueAsString(booking(night, 1)), key);
		assertEquals(201, retry.status());
		assertTrue(retry.body().path("receiptNumber").asText().endsWith("/000001"));
	}

	private Night inventory(int capacity) throws Exception {
		UUID house = createHouse(exchange);
		return createNight(exchange, house, createRoomType(exchange, house, "Standard"), STAY_DATE, capacity);
	}

	private BookingRequest booking(Night night, int quantity) {
		return new BookingRequest(night.typeId(), night.date(), quantity, NAME, PHONE);
	}

	private UUID bookingId(Reply response) {
		return UUID.fromString(response.body().path("bookingId").asText());
	}

	private ResultActions submit(String path, String body, String... keys) throws Exception {
		var request = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
		if (keys.length > 0) {
			request.header("Idempotency-Key", (Object[]) keys);
		}
		return mvc.perform(request);
	}

	private void assertConflict(String path, BookingRequest booking, String key) throws Exception {
		submit(path, json.writeValueAsString(booking), key).andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"))
				.andExpect(jsonPath("$.bookingId").doesNotExist());
	}

	private void assertKeyMissing(String key) {
		assertEquals(0, jdbc.queryForObject("select count(*) from booking_idempotency where idempotency_key = ?",
				Integer.class, key));
	}
}
