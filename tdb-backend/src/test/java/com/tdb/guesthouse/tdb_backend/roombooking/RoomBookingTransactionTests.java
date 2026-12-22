package com.tdb.guesthouse.tdb_backend.roombooking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.NightlyInventoryRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.RoomTypeRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.service.GuestHouseService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.NightlyInventoryService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.RoomTypeService;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=SET LOCK_TIMEOUT 250")
@AutoConfigureMockMvc
@Timeout(20)
class RoomBookingTransactionTests {

	private static final LocalDate STAY_DATE = LocalDate.of(2027, 5, 1);
	private static final int CAPACITY = 2;
	private static final String BOOKING_PATH = "/api/v1/guest-houses/{guestHouseId}/bookings";

	@Autowired private GuestHouseService guestHouseService;
	@Autowired private RoomTypeService roomTypeService;
	@Autowired private NightlyInventoryService inventoryService;
	@Autowired private DataSource dataSource;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private MockMvc mvc;
	@Autowired private ObjectMapper json;

	private UUID guestHouseId;
	private UUID roomTypeId;
	private UUID inventoryId;
	private String key;

	@BeforeEach
	void createCommittedInventory() {
		key = UUID.randomUUID().toString();
		guestHouseId = guestHouseService.create(new GuestHouseRequest("Transaction House")).id();
		roomTypeId = roomTypeService.create(guestHouseId, new RoomTypeRequest("Standard")).id();
		inventoryId = inventoryService.create(guestHouseId, roomTypeId,
				new NightlyInventoryRequest(STAY_DATE, LocalTime.of(14, 0), CAPACITY)).id();
	}

	@Test
	void failedInsertRollsBackReservationAndLeavesRoomsAvailable() throws Exception {
		String constraint = "reject_booking_" + inventoryId.toString().replace("-", "");
		jdbc.execute("alter table room_bookings add constraint " + constraint
				+ " check (nightly_inventory_id <> UUID '" + inventoryId + "')");
		try {
			assertError(book(), 409, "RESOURCE_CONFLICT");
			assertInventory(CAPACITY, 0);
			assertKeyCount(0);
		} finally {
			jdbc.execute("alter table room_bookings drop constraint " + constraint);
		}

		book().andExpect(status().isCreated()).andExpect(jsonPath("$.roomCount").value(CAPACITY));
		assertInventory(0, 1);
		assertKeyCount(1);
	}

	@Test
	void lockTimeoutIsServerErrorAndLeavesInventoryUntouched() throws Exception {
		try (Connection holder = dataSource.getConnection()) {
			holder.setAutoCommit(false);
			try (var lock = holder.prepareStatement("select id from nightly_room_inventory where id = ? for update")) {
				lock.setObject(1, inventoryId);
				try (var rows = lock.executeQuery()) {
					assertTrue(rows.next(), "The fixture inventory must be locked");
				}
				assertError(book(), 500, "INTERNAL_ERROR");
			} finally {
				holder.rollback();
			}
		}
		assertInventory(CAPACITY, 0);
		assertKeyCount(0);
	}

	@Test
	void unrelatedBookingUniqueViolationRollsBackAndDoesNotReplay() throws Exception {
		book(UUID.randomUUID().toString(), 1).andExpect(status().isCreated());
		String column = "unique_booking_" + inventoryId.toString().replace("-", "");
		jdbc.execute("alter table room_bookings add column " + column
				+ " uuid generated always as (case when nightly_inventory_id = UUID '" + inventoryId
				+ "' then nightly_inventory_id end) unique");
		try {
			assertError(book(key, 1), 409, "RESOURCE_CONFLICT");
			assertInventory(1, 1);
			assertKeyCount(0);
		} finally {
			jdbc.execute("alter table room_bookings drop column " + column);
		}
		book(key, 1).andExpect(status().isCreated());
		assertInventory(0, 2);
		assertKeyCount(1);
	}

	@Test
	void failedSnapshotWriteRollsBackTheBookingAndReservation() throws Exception {
		String constraint = "reject_snapshot_" + inventoryId.toString().replace("-", "");
		jdbc.execute("alter table booking_idempotency add constraint " + constraint
				+ " check (idempotency_key <> '" + key + "' or response_status is null)");
		try {
			assertError(book(), 409, "RESOURCE_CONFLICT");
			assertInventory(CAPACITY, 0);
			assertKeyCount(0);
		} finally {
			jdbc.execute("alter table booking_idempotency drop constraint " + constraint);
		}
		book().andExpect(status().isCreated());
		assertInventory(0, 1);
		assertKeyCount(1);
	}

	@Test
	void claimLockTimeoutIsRetryableAfterTheHolderRollsBack() throws Exception {
		try (Connection holder = dataSource.getConnection()) {
			holder.setAutoCommit(false);
			try (var insert = holder.prepareStatement("""
					insert into booking_idempotency (idempotency_key, request_fingerprint, created_at) values (?, ?, ?)
					""")) {
				insert.setString(1, key);
				insert.setString(2, "0".repeat(64));
				insert.setObject(3, OffsetDateTime.parse("2027-01-01T00:00:00Z"));
				assertEquals(1, insert.executeUpdate());
				assertError(book(), 503, "IDEMPOTENCY_RETRY_LATER");
			} finally {
				holder.rollback();
			}
		}
		assertInventory(CAPACITY, 0);
		assertKeyCount(0);
		book().andExpect(status().isCreated());
		assertInventory(0, 1);
		assertKeyCount(1);
	}

	@Test
	void schemaRejectsIncompleteSnapshotsAndUnknownBookings() {
		var creationTime = OffsetDateTime.parse("2027-01-01T00:00:00Z");
		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
				insert into booking_idempotency (idempotency_key, request_fingerprint, created_at, response_status)
				values (?, ?, ?, 201)
				""", key, "0".repeat(64), creationTime));
		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
				insert into booking_idempotency
				(idempotency_key, request_fingerprint, created_at, booking_id, response_status, response_body)
				values (?, ?, ?, ?, 201, '{}')
				""", key, "0".repeat(64), creationTime, UUID.randomUUID()));
		assertKeyCount(0);
	}

	private ResultActions book() throws Exception {
		return book(key, CAPACITY);
	}

	private ResultActions book(String requestKey, int quantity) throws Exception {
		return mvc.perform(post(BOOKING_PATH, guestHouseId)
				.header("Idempotency-Key", requestKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsBytes(
						new BookingRequest(roomTypeId, STAY_DATE, quantity, "Test Devotee", "0123456789"))));
	}

	private void assertKeyCount(int expected) {
		assertEquals(expected, jdbc.queryForObject("select count(*) from booking_idempotency where idempotency_key = ?",
				Integer.class, key));
	}

	private void assertError(ResultActions result, int statusCode, String code) throws Exception {
		result.andExpect(status().is(statusCode))
				.andExpect(jsonPath("$.timestamp").isString())
				.andExpect(jsonPath("$.status").value(statusCode))
				.andExpect(jsonPath("$.code").value(code))
				.andExpect(jsonPath("$.message").isNotEmpty())
				.andExpect(jsonPath("$.path").value(BOOKING_PATH.replace("{guestHouseId}", guestHouseId.toString())))
				.andExpect(jsonPath("$.fieldErrors").isArray())
				.andExpect(jsonPath("$.fieldErrors").isEmpty());
	}

	private void assertInventory(int remaining, int bookingCount) throws Exception {
		assertEquals(remaining, jdbc.queryForObject(
				"select available_rooms from nightly_room_inventory where id = ?", Integer.class, inventoryId));
		assertEquals(bookingCount, jdbc.queryForObject(
				"select count(*) from room_bookings where nightly_inventory_id = ?", Integer.class, inventoryId));
		mvc.perform(get("/api/v1/guest-houses/{house}/room-types/{type}/nights/{date}",
				guestHouseId, roomTypeId, STAY_DATE))
				.andExpect(status().isOk()).andExpect(jsonPath("$.remainingRooms").value(remaining));
	}
}
