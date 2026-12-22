package com.tdb.guesthouse.tdb_backend.roombooking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tdb.guesthouse.tdb_backend.TdbBackendApplication;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingCreationResult;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.NightlyInventoryRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.RoomTypeRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.model.BookingStatus;
import com.tdb.guesthouse.tdb_backend.roombooking.service.BookingCreationService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.BookingService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.GuestHouseService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.NightlyInventoryService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.RoomTypeService;

class BookingCancellationSchemaUpgradeTests {

	@Test
	@Timeout(75)
	void upgradesPopulatedP3SchemaAndPreservesCreationReplay() throws Exception {
		String url = "jdbc:h2:mem:p4_upgrade_" + UUID.randomUUID() + ";DB_CLOSE_ON_EXIT=FALSE";
		String key = UUID.randomUUID().toString();
		try (Connection anchor = DriverManager.getConnection(url, "sa", "")) {
			var datasource = new SingleConnectionDataSource(anchor, true);
			var jdbc = new JdbcTemplate(datasource);
			UUID houseId;
			UUID inventoryId;
			UUID bookingId;
			BookingRequest request;
			BookingCreationResult original;
			try (var initial = application(url, "create")) {
				houseId = initial.getBean(GuestHouseService.class).create(new GuestHouseRequest("Upgrade House")).id();
				UUID typeId = initial.getBean(RoomTypeService.class).create(houseId, new RoomTypeRequest("Standard")).id();
				inventoryId = initial.getBean(NightlyInventoryService.class).create(houseId, typeId,
						new NightlyInventoryRequest(CancellationTestClock.STAY_DATE, LocalTime.of(14, 0), 5)).id();
				request = new BookingRequest(typeId, CancellationTestClock.STAY_DATE, 2, "Test Devotee", "0123456789");
				original = initial.getBean(BookingCreationService.class).create(key, houseId, request);
				bookingId = UUID.fromString(initial.getBean(ObjectMapper.class).readTree(original.body())
						.path("bookingId").asText());
			}

			// Return the fixture to the P3 schema while retaining its booking, inventory, and idempotency rows.
			jdbc.execute("alter table room_bookings drop constraint ck_booking_cancellation");
			jdbc.execute("alter table room_bookings drop column cancelled_at");
			jdbc.execute("alter table room_bookings drop column status");
			var migration = new ResourceDatabasePopulator(new ClassPathResource("db/booking-cancellation-h2.sql"));
			migration.execute(datasource);
			migration.execute(datasource);

			try (var upgraded = application(url, "validate")) {
				var booking = upgraded.getBean(BookingService.class).get(bookingId);
				assertEquals(BookingStatus.CONFIRMED, booking.status());
				assertNull(booking.cancelledAt());
				assertEquals(bookingId, booking.booking().bookingId());
				assertEquals(2, booking.booking().roomCount());
				assertEquals(original, upgraded.getBean(BookingCreationService.class).create(key, houseId, request));
				assertEquals(KeySnapshot.from(original, bookingId), jdbc.queryForObject("""
						select booking_id, response_status, response_body from booking_idempotency where idempotency_key = ?
						""", (row, index) -> new KeySnapshot(row.getObject("booking_id", UUID.class),
								row.getInt("response_status"), row.getString("response_body")), key));
				assertEquals(3, jdbc.queryForObject("select available_rooms from nightly_room_inventory where id = ?",
						Integer.class, inventoryId));
				assertEquals(1, jdbc.queryForObject("select count(*) from room_bookings", Integer.class));
			}
		}
	}

	private ConfigurableApplicationContext application(String url, String ddlMode) {
		return new SpringApplicationBuilder(TdbBackendApplication.class)
				.web(WebApplicationType.NONE)
				.run("--spring.datasource.url=" + url, "--spring.jpa.hibernate.ddl-auto=" + ddlMode);
	}

	private record KeySnapshot(UUID bookingId, int status, String body) {
		static KeySnapshot from(BookingCreationResult result, UUID bookingId) {
			return new KeySnapshot(bookingId, result.status(), result.body());
		}
	}
}
