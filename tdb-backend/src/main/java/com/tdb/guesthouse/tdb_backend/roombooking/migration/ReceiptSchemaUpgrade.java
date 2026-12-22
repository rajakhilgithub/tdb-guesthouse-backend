package com.tdb.guesthouse.tdb_backend.roombooking.migration;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

public final class ReceiptSchemaUpgrade {

	private static final String GUEST_HOUSES = "GUEST_HOUSES";
	private static final String ROOM_BOOKINGS = "ROOM_BOOKINGS";
	private static final String BOOKING_IDEMPOTENCY = "BOOKING_IDEMPOTENCY";

	private ReceiptSchemaUpgrade() {
	}

	public static void apply(DataSource dataSource) {
		try (Connection connection = dataSource.getConnection()) {
			if (schemaIsUpgraded(connection)) {
				return;
			}
			if (hasRows(connection, ROOM_BOOKINGS) || hasRows(connection, BOOKING_IDEMPOTENCY)) {
				throw new IllegalStateException(
						"P5 receipt migration refused: existing bookings or idempotency records require an approved backfill");
			}
			if (!tableExists(connection, GUEST_HOUSES)) {
				return;
			}
			upgradeGuestHouses(connection);
			upgradeBookings(connection);
			createReceiptCounters(connection);
		} catch (SQLException exception) {
			throw new IllegalStateException("P5 receipt schema upgrade failed", exception);
		}
	}

	private static boolean schemaIsUpgraded(Connection connection) throws SQLException {
		return hasColumn(connection, GUEST_HOUSES, "CODE")
				&& tableExists(connection, "GUEST_HOUSE_CODE_ALLOCATOR")
				&& hasColumn(connection, ROOM_BOOKINGS, "CREATED_AT")
				&& hasColumn(connection, ROOM_BOOKINGS, "RECEIPT_NUMBER")
				&& tableExists(connection, "RECEIPT_COUNTERS");
	}

	private static void upgradeGuestHouses(Connection connection) throws SQLException {
		execute(connection, "ALTER TABLE guest_houses ADD COLUMN IF NOT EXISTS code VARCHAR(10)");

		List<UUID> missingCodes = new ArrayList<>();
		try (Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT id FROM guest_houses WHERE code IS NULL ORDER BY id")) {
			while (result.next()) {
				missingCodes.add(result.getObject(1, UUID.class));
			}
		}

		long sequence = maximumGeneratedCodeSequence(connection);
		for (UUID id : missingCodes) {
			if (sequence == 99_999_999L) {
				throw new IllegalStateException("Guest-house code sequence is exhausted during P5 migration");
			}
			String code = "GH" + "%08d".formatted(++sequence);
			try (PreparedStatement update = connection.prepareStatement(
					"UPDATE guest_houses SET code = ? WHERE id = ? AND code IS NULL")) {
				update.setString(1, code);
				update.setObject(2, id);
				update.executeUpdate();
			}
		}

		execute(connection, "ALTER TABLE guest_houses ALTER COLUMN code SET NOT NULL");
		execute(connection, """
				ALTER TABLE guest_houses ADD CONSTRAINT IF NOT EXISTS ck_guest_house_code_format
				CHECK (code REGEXP '^[A-Z0-9]{2,10}$')
				""");
		execute(connection, """
				ALTER TABLE guest_houses ADD CONSTRAINT IF NOT EXISTS uk_guest_house_code UNIQUE (code)
				""");
		execute(connection, """
				CREATE TABLE IF NOT EXISTS guest_house_code_allocator (
					id INT PRIMARY KEY CHECK (id = 1),
					last_sequence BIGINT NOT NULL CHECK (last_sequence BETWEEN 0 AND 99999999)
				)
				""");
		execute(connection, """
				MERGE INTO guest_house_code_allocator target
				USING (VALUES (1, %d)) source(id, last_sequence)
				ON target.id = source.id
				WHEN MATCHED THEN UPDATE SET target.last_sequence = GREATEST(target.last_sequence, source.last_sequence)
				WHEN NOT MATCHED THEN INSERT (id, last_sequence)
				VALUES (source.id, source.last_sequence)
				""".formatted(sequence));
	}

	private static long maximumGeneratedCodeSequence(Connection connection) throws SQLException {
		long maximum = 0;
		try (Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery(
						"SELECT code FROM guest_houses WHERE code LIKE 'GH%'")) {
			while (result.next()) {
				String code = result.getString(1);
				if (code.matches("GH[0-9]{8}")) {
					maximum = Math.max(maximum, Long.parseLong(code.substring(2)));
				}
			}
		}
		return maximum;
	}

	private static void upgradeBookings(Connection connection) throws SQLException {
		if (!tableExists(connection, ROOM_BOOKINGS)) {
			return;
		}
		execute(connection, """
				ALTER TABLE room_bookings ADD COLUMN IF NOT EXISTS created_at TIMESTAMP(6) WITH TIME ZONE
				""");
		execute(connection, """
				ALTER TABLE room_bookings ADD COLUMN IF NOT EXISTS receipt_number VARCHAR(100)
				""");
		execute(connection, "ALTER TABLE room_bookings ALTER COLUMN created_at SET NOT NULL");
		execute(connection, "ALTER TABLE room_bookings ALTER COLUMN receipt_number SET NOT NULL");
		execute(connection, """
				ALTER TABLE room_bookings ADD CONSTRAINT IF NOT EXISTS uk_booking_receipt_number
				UNIQUE (receipt_number)
				""");
	}

	private static void createReceiptCounters(Connection connection) throws SQLException {
		execute(connection, """
				CREATE TABLE IF NOT EXISTS receipt_counters (
					guest_house_id UUID NOT NULL,
					financial_year_start INT NOT NULL CHECK (financial_year_start >= 1),
					last_sequence INT NOT NULL CHECK (last_sequence BETWEEN 0 AND 999999),
					CONSTRAINT pk_receipt_counters PRIMARY KEY (guest_house_id, financial_year_start),
					CONSTRAINT fk_receipt_counters_guest_house FOREIGN KEY (guest_house_id)
						REFERENCES guest_houses (id)
				)
				""");
	}

	private static boolean hasRows(Connection connection, String table) throws SQLException {
		if (!tableExists(connection, table)) {
			return false;
		}
		try (Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT 1 FROM " + table + " FETCH FIRST 1 ROW ONLY")) {
			return result.next();
		}
	}

	private static boolean tableExists(Connection connection, String table) throws SQLException {
		DatabaseMetaData metadata = connection.getMetaData();
		try (ResultSet tables = metadata.getTables(null, null, table, new String[] { "TABLE" })) {
			return tables.next();
		}
	}

	private static boolean hasColumn(Connection connection, String table, String column) throws SQLException {
		if (!tableExists(connection, table)) {
			return false;
		}
		try (ResultSet columns = connection.getMetaData().getColumns(null, null, table, column)) {
			return columns.next();
		}
	}

	private static void execute(Connection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
	}
}
