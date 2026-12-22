package com.tdb.guesthouse.tdb_backend.roombooking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import com.tdb.guesthouse.tdb_backend.roombooking.migration.ReceiptSchemaUpgrade;

class ReceiptSchemaUpgradeTests {

	@Test
	void upgradesEmptyBookingHistoryAndPreservesExistingGuestHouseIdentity() {
		JdbcTemplate jdbc = database();
		UUID firstId = UUID.fromString("00000000-0000-0000-0000-000000000001");
		UUID secondId = UUID.fromString("00000000-0000-0000-0000-000000000002");
		jdbc.execute("CREATE TABLE guest_houses (id UUID PRIMARY KEY, name VARCHAR(100) NOT NULL)");
		jdbc.update("INSERT INTO guest_houses (id, name) VALUES (?, ?)", firstId, "First House");
		jdbc.update("INSERT INTO guest_houses (id, name) VALUES (?, ?)", secondId, "Second House");
		jdbc.execute("CREATE TABLE room_bookings (id UUID PRIMARY KEY)");
		jdbc.execute("CREATE TABLE booking_idempotency (idempotency_key VARCHAR(128) PRIMARY KEY)");

		ReceiptSchemaUpgrade.apply(jdbc.getDataSource());
		ReceiptSchemaUpgrade.apply(jdbc.getDataSource());

		assertEquals("First House", jdbc.queryForObject(
				"SELECT name FROM guest_houses WHERE id = ?", String.class, firstId));
		assertEquals("GH00000001", jdbc.queryForObject(
				"SELECT code FROM guest_houses WHERE id = ?", String.class, firstId));
		assertEquals("GH00000002", jdbc.queryForObject(
				"SELECT code FROM guest_houses WHERE id = ?", String.class, secondId));
		assertEquals(2L, jdbc.queryForObject(
				"SELECT last_sequence FROM guest_house_code_allocator WHERE id = 1", Long.class));
		assertTrue(hasColumn(jdbc.getDataSource(), "ROOM_BOOKINGS", "CREATED_AT"));
		assertTrue(hasColumn(jdbc.getDataSource(), "ROOM_BOOKINGS", "RECEIPT_NUMBER"));
		assertTrue(hasTable(jdbc.getDataSource(), "RECEIPT_COUNTERS"));
		assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM guest_houses", Integer.class));

		jdbc.update("""
				INSERT INTO room_bookings (id, created_at, receipt_number)
				VALUES (?, TIMESTAMP WITH TIME ZONE '2027-01-01 00:00:00+00', ?)
				""", UUID.randomUUID(), "GH00000001/2026-27/000001");
		ReceiptSchemaUpgrade.apply(jdbc.getDataSource());
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM room_bookings", Integer.class));
	}

	@Test
	void refusesLegacyBookingsBeforeChangingSchemaOrData() {
		JdbcTemplate jdbc = database();
		UUID guestHouseId = UUID.randomUUID();
		jdbc.execute("CREATE TABLE guest_houses (id UUID PRIMARY KEY, name VARCHAR(100) NOT NULL)");
		jdbc.update("INSERT INTO guest_houses (id, name) VALUES (?, ?)", guestHouseId, "Legacy House");
		jdbc.execute("CREATE TABLE room_bookings (id UUID PRIMARY KEY)");
		jdbc.update("INSERT INTO room_bookings (id) VALUES (?)", UUID.randomUUID());
		jdbc.execute("CREATE TABLE booking_idempotency (idempotency_key VARCHAR(128) PRIMARY KEY)");

		assertThrows(IllegalStateException.class, () -> ReceiptSchemaUpgrade.apply(jdbc.getDataSource()));

		assertFalse(hasColumn(jdbc.getDataSource(), "GUEST_HOUSES", "CODE"));
		assertEquals("Legacy House", jdbc.queryForObject(
				"SELECT name FROM guest_houses WHERE id = ?", String.class, guestHouseId));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM room_bookings", Integer.class));
		assertFalse(hasTable(jdbc.getDataSource(), "RECEIPT_COUNTERS"));
	}

	@Test
	void refusesOrphanedIdempotencyHistoryBeforeChangingSchema() {
		JdbcTemplate jdbc = database();
		jdbc.execute("CREATE TABLE guest_houses (id UUID PRIMARY KEY, name VARCHAR(100) NOT NULL)");
		jdbc.execute("CREATE TABLE room_bookings (id UUID PRIMARY KEY)");
		jdbc.execute("CREATE TABLE booking_idempotency (idempotency_key VARCHAR(128) PRIMARY KEY)");
		jdbc.update("INSERT INTO booking_idempotency (idempotency_key) VALUES (?)", "legacy-key");

		assertThrows(IllegalStateException.class, () -> ReceiptSchemaUpgrade.apply(jdbc.getDataSource()));

		assertFalse(hasColumn(jdbc.getDataSource(), "GUEST_HOUSES", "CODE"));
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM booking_idempotency", Integer.class));
	}

	private JdbcTemplate database() {
		DriverManagerDataSource dataSource = new DriverManagerDataSource();
		dataSource.setDriverClassName("org.h2.Driver");
		dataSource.setUrl("jdbc:h2:mem:receipt-upgrade-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
		dataSource.setUsername("sa");
		dataSource.setPassword("");
		return new JdbcTemplate(dataSource);
	}

	private boolean hasColumn(javax.sql.DataSource dataSource, String table, String column) {
		try (Connection connection = dataSource.getConnection()) {
			DatabaseMetaData metadata = connection.getMetaData();
			try (ResultSet columns = metadata.getColumns(null, null, table, column)) {
				return columns.next();
			}
		} catch (SQLException exception) {
			throw new AssertionError(exception);
		}
	}

	private boolean hasTable(javax.sql.DataSource dataSource, String table) {
		try (Connection connection = dataSource.getConnection()) {
			DatabaseMetaData metadata = connection.getMetaData();
			try (ResultSet tables = metadata.getTables(null, null, table, new String[] { "TABLE" })) {
				return tables.next();
			}
		} catch (SQLException exception) {
			throw new AssertionError(exception);
		}
	}
}
