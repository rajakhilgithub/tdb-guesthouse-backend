package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingCreationResult;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;

@Service
public class BookingCreationService {

	private final BookingIdempotencyTransactions transactions;

	public BookingCreationService(BookingIdempotencyTransactions transactions) {
		this.transactions = transactions;
	}

	public BookingCreationResult create(String key, UUID guestHouseId, BookingRequest request) {
		String fingerprint = BookingRequestFingerprint.of(guestHouseId, request);
		try {
			return transactions.create(key, fingerprint, guestHouseId, request);
		} catch (BookingIdempotencyTransactions.DuplicateClaim exception) {
			return transactions.replay(key, fingerprint);
		}
	}
}
