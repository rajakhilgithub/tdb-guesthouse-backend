package com.tdb.guesthouse.tdb_backend.roombooking.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

import com.tdb.guesthouse.tdb_backend.roombooking.service.GuestHouseService;

@RestController
@RequestMapping("/api/v1/guest-houses")
public class GuestHouseController {

	private final GuestHouseService guestHouseService;

	public GuestHouseController(GuestHouseService guestHouseService) {
		this.guestHouseService = guestHouseService;
	}

	@PostMapping
	public ResponseEntity<GuestHouseResponse> create(@Valid @RequestBody GuestHouseRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(guestHouseService.create(request));
	}
}
