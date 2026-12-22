package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;

final class BookingRequestFingerprint {

	private static final ObjectWriter CANONICAL_JSON = new ObjectMapper().writer();

	private BookingRequestFingerprint() {
	}

	static String of(UUID guestHouseId, BookingRequest request) {
		var fields = List.of("booking-v1", guestHouseId.toString(), request.roomTypeId().toString(),
				request.stayDate().toString(), request.roomCount(), request.devoteeName().trim(), request.devoteePhone().trim());
		try {
			byte[] canonicalRequest = CANONICAL_JSON.writeValueAsBytes(fields);
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonicalRequest));
		} catch (JsonProcessingException | NoSuchAlgorithmException exception) {
			throw new IllegalStateException("Could not fingerprint booking request", exception);
		}
	}
}
