package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingCreationResult;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.BookingIdempotency;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.BookingIdempotencyRepository;

@Service
public class BookingIdempotencyTransactions {

	private static final String UNIQUE_VIOLATION = "23505";
	private static final int H2_LOCK_TIMEOUT = 50200;

	private final JdbcTemplate jdbc;
	private final BookingIdempotencyRepository records;
	private final BookingService bookings;
	private final ObjectMapper json;
	private final Clock clock;

	public BookingIdempotencyTransactions(JdbcTemplate jdbc, BookingIdempotencyRepository records,
			BookingService bookings, ObjectMapper json, Clock clock) {
		this.jdbc = jdbc;
		this.records = records;
		this.bookings = bookings;
		this.json = json;
		this.clock = clock;
	}

	@Transactional
	public BookingCreationResult create(String key, String fingerprint, UUID guestHouseId, BookingRequest request) {
		claim(key, fingerprint);
		BookingResponse booking = bookings.create(guestHouseId, request);
		BookingCreationResult result = snapshot(booking);
		int updated = jdbc.update("""
				update booking_idempotency set booking_id = ?, response_status = ?, response_body = ?
				where idempotency_key = ?
				""", booking.bookingId(), result.status(), result.body(), key);
		if (updated != 1) {
			throw new IllegalStateException("Booking claim could not be completed");
		}
		return result;
	}

	@Transactional(readOnly = true)
	public BookingCreationResult replay(String key, String fingerprint) {
		BookingIdempotency record = records.findById(key)
				.orElseThrow(() -> new IllegalStateException("Committed booking claim was not found"));
		if (record.getResponseStatus() == null || record.getResponseBody() == null) {
			throw new IllegalStateException("Committed booking claim has no response");
		}
		if (!record.getRequestFingerprint().equals(fingerprint)) {
			throw RoomBookingException.conflict("IDEMPOTENCY_CONFLICT", "The key was used for a different booking request");
		}
		return new BookingCreationResult(record.getResponseStatus(), record.getResponseBody());
	}

	private void claim(String key, String fingerprint) {
		try {
			jdbc.update("""
					insert into booking_idempotency (idempotency_key, request_fingerprint, created_at) values (?, ?, ?)
					""", key, fingerprint, OffsetDateTime.now(clock));
		} catch (DataAccessException exception) {
			for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
				if (cause instanceof SQLException sql) {
					if (UNIQUE_VIOLATION.equals(sql.getSQLState())) {
						// The key is the only unique constraint on the claim insert.
						throw new DuplicateClaim();
					}
					if (sql.getErrorCode() == H2_LOCK_TIMEOUT) {
						throw new RoomBookingException(HttpStatus.SERVICE_UNAVAILABLE, "IDEMPOTENCY_RETRY_LATER",
								"The booking key is temporarily unavailable. Retry with the same key.");
					}
				}
			}
			throw exception;
		}
	}

	private BookingCreationResult snapshot(BookingResponse booking) {
		try {
			return new BookingCreationResult(HttpStatus.CREATED.value(), json.writeValueAsString(booking));
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("Could not store booking response", exception);
		}
	}

	static final class DuplicateClaim extends RuntimeException {
	}
}
