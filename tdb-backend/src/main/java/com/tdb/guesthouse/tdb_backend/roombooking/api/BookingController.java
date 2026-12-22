package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

import com.tdb.guesthouse.tdb_backend.roombooking.service.BookingCreationService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.BookingService;

@RestController
public class BookingController {

	static final String IDEMPOTENCY_KEY = "Idempotency-Key";
	private static final Pattern KEY_FORMAT = Pattern.compile("[A-Za-z0-9._~-]{1,128}");

	private final BookingService bookingService;
	private final BookingCreationService bookingCreationService;

	public BookingController(BookingService bookingService, BookingCreationService bookingCreationService) {
		this.bookingService = bookingService;
		this.bookingCreationService = bookingCreationService;
	}

	@PostMapping("/api/v1/guest-houses/{guestHouseId}/bookings")
	public ResponseEntity<String> create(
			@PathVariable UUID guestHouseId,
			@RequestHeader HttpHeaders headers,
			@Valid @RequestBody BookingRequest request) {
		var keys = headers.get(IDEMPOTENCY_KEY);
		if (keys == null || keys.size() != 1 || !KEY_FORMAT.matcher(keys.getFirst()).matches()) {
			throw new InvalidIdempotencyKey();
		}
		var result = bookingCreationService.create(keys.getFirst(), guestHouseId, request);
		return ResponseEntity.status(result.status()).contentType(MediaType.APPLICATION_JSON).body(result.body());
	}

	@GetMapping("/api/v1/bookings/{bookingId}")
	public BookingDetailsResponse get(@PathVariable UUID bookingId) {
		return bookingService.get(bookingId);
	}

	@PostMapping("/api/v1/bookings/{bookingId}/cancel")
	public BookingDetailsResponse cancel(@PathVariable UUID bookingId) {
		return bookingService.cancel(bookingId);
	}

	static final class InvalidIdempotencyKey extends RuntimeException {
	}
}
