package com.tdb.guesthouse.tdb_backend.roombooking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.IllegalTransactionStateException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.NightlyInventoryRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.RoomTypeRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.service.ReceiptNumberService;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(ReceiptGenerationTests.ClockConfiguration.class)
class ReceiptGenerationTests {

	private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private ReceiptNumberService receiptNumbers;

	@Test
	void receiptAllocationRequiresAnExistingBookingTransaction() {
		assertThrows(IllegalTransactionStateException.class,
				() -> receiptNumbers.allocate(UUID.randomUUID(), clock.instant()));
	}

	@Test
	void receiptUsesMarch31FinancialYearThenStartsNewSequenceAtExactAprilMidnight() throws Exception {
		clock.setInstant(Instant.parse("2027-03-31T18:29:59Z"));
		GuestHouseFixture house = createHouseAndInventory("Boundary House", LocalDate.of(2027, 4, 2));
		String marchReceipt = createBooking(house, LocalDate.of(2027, 4, 2));
		assertEquals(house.code() + "/2026-27/000001", marchReceipt);
		assertEquals(Instant.parse("2027-03-31T18:29:59Z"), jdbc.queryForObject(
				"SELECT created_at FROM room_bookings WHERE receipt_number = ?",
				java.time.OffsetDateTime.class, marchReceipt).toInstant());

		clock.setInstant(Instant.parse("2027-03-31T18:30:00Z"));
		createInventory(house, LocalDate.of(2027, 4, 3));
		String aprilReceipt = createBooking(house, LocalDate.of(2027, 4, 3));
		assertEquals(house.code() + "/2027-28/000001", aprilReceipt);
	}

	@Test
	void guestHouseSequencesAreIndependentWithinOneFinancialYear() throws Exception {
		clock.setInstant(Instant.parse("2027-05-01T00:00:00Z"));
		GuestHouseFixture firstHouse = createHouseAndInventory("First Sequence House", LocalDate.of(2027, 5, 10));
		GuestHouseFixture secondHouse = createHouseAndInventory("Second Sequence House", LocalDate.of(2027, 5, 10));

		assertEquals(firstHouse.code() + "/2027-28/000001",
				createBooking(firstHouse, LocalDate.of(2027, 5, 10)));
		assertEquals(secondHouse.code() + "/2027-28/000001",
				createBooking(secondHouse, LocalDate.of(2027, 5, 10)));
		createInventory(firstHouse, LocalDate.of(2027, 5, 11));
		assertEquals(firstHouse.code() + "/2027-28/000002",
				createBooking(firstHouse, LocalDate.of(2027, 5, 11)));
	}

	@Test
	void sequenceExhaustionRejectsBookingWithoutConsumingInventory() throws Exception {
		clock.setInstant(Instant.parse("2027-05-01T00:00:00Z"));
		GuestHouseFixture house = createHouseAndInventory("Exhausted House", LocalDate.of(2027, 5, 12));
		jdbc.update("""
				INSERT INTO receipt_counters (guest_house_id, financial_year_start, last_sequence)
				VALUES (?, 2027, 999999)
				""", house.id());

		mockMvc.perform(post("/api/v1/guest-houses/{guestHouseId}/bookings", house.id())
				.header("Idempotency-Key", UUID.randomUUID().toString())
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new BookingRequest(
						house.roomTypeId(), LocalDate.of(2027, 5, 12), 1, "Test Devotee", "0123456789"))))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("RECEIPT_SEQUENCE_EXHAUSTED"));
		assertEquals(2, jdbc.queryForObject("""
				SELECT available_rooms FROM nightly_room_inventory
				WHERE room_type_id = ? AND stay_date = ?
				""", Integer.class, house.roomTypeId(), LocalDate.of(2027, 5, 12)));
		assertEquals(999999, jdbc.queryForObject("""
				SELECT last_sequence FROM receipt_counters
				WHERE guest_house_id = ? AND financial_year_start = 2027
				""", Integer.class, house.id()));
	}

	private GuestHouseFixture createHouseAndInventory(String name, LocalDate stayDate) throws Exception {
		MvcResult houseResult = mockMvc.perform(post("/api/v1/guest-houses")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new GuestHouseRequest(name))))
			.andExpect(status().isCreated())
			.andReturn();
		JsonNode house = objectMapper.readTree(houseResult.getResponse().getContentAsByteArray());
		UUID houseId = UUID.fromString(house.get("id").asText());

		MvcResult roomTypeResult = mockMvc.perform(post("/api/v1/guest-houses/{guestHouseId}/room-types", houseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new RoomTypeRequest("Standard"))))
			.andExpect(status().isCreated())
			.andReturn();
		UUID roomTypeId = UUID.fromString(objectMapper.readTree(roomTypeResult.getResponse().getContentAsByteArray())
				.get("id").asText());
		GuestHouseFixture fixture = new GuestHouseFixture(houseId, house.get("code").asText(), roomTypeId);
		createInventory(fixture, stayDate);
		return fixture;
	}

	private void createInventory(GuestHouseFixture house, LocalDate stayDate) throws Exception {
		mockMvc.perform(post("/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights",
						house.id(), house.roomTypeId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new NightlyInventoryRequest(stayDate, LocalTime.of(14, 0), 2))))
			.andExpect(status().isCreated());
	}

	private String createBooking(GuestHouseFixture house, LocalDate stayDate) throws Exception {
		MvcResult result = mockMvc.perform(post("/api/v1/guest-houses/{guestHouseId}/bookings", house.id())
				.header("Idempotency-Key", UUID.randomUUID().toString())
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new BookingRequest(
						house.roomTypeId(), stayDate, 1, "Test Devotee", "0123456789"))))
			.andExpect(status().isCreated())
			.andReturn();
		return objectMapper.readTree(result.getResponse().getContentAsByteArray())
				.get("receiptNumber").asText();
	}

	private record GuestHouseFixture(UUID id, String code, UUID roomTypeId) {
	}

	@TestConfiguration
	static class ClockConfiguration {

		@Bean
		@Primary
		MutableClock mutableBusinessClock() {
			return new MutableClock(Instant.parse("2027-01-01T00:00:00Z"), BUSINESS_ZONE);
		}
	}

	static class MutableClock extends Clock {

		private volatile Instant instant;
		private final ZoneId zone;

		MutableClock(Instant instant, ZoneId zone) {
			this.instant = instant;
			this.zone = zone;
		}

		void setInstant(Instant instant) {
			this.instant = instant;
		}

		@Override
		public ZoneId getZone() {
			return zone;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return new MutableClock(instant, zone);
		}

		@Override
		public Instant instant() {
			return instant;
		}
	}
}
