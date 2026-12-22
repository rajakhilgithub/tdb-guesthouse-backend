package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.util.Optional;

import org.springframework.data.repository.Repository;

import com.tdb.guesthouse.tdb_backend.roombooking.model.BookingIdempotency;

public interface BookingIdempotencyRepository extends Repository<BookingIdempotency, String> {

	Optional<BookingIdempotency> findById(String key);
}
