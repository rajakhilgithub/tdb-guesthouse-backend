package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

import com.tdb.guesthouse.tdb_backend.roombooking.service.BookingService;

@RestController
public class BookingController {

	private final BookingService bookingService;

	public BookingController(BookingService bookingService) {
		this.bookingService = bookingService;
	}

	@PostMapping("/api/v1/guest-houses/{guestHouseId}/bookings")
	public ResponseEntity<BookingResponse> create(
			@PathVariable UUID guestHouseId,
			@Valid @RequestBody BookingRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(bookingService.create(guestHouseId, request));
	}

	@GetMapping("/api/v1/bookings/{bookingId}")
	public BookingResponse get(@PathVariable UUID bookingId) {
		return bookingService.get(bookingId);
	}
}
