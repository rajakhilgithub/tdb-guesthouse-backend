package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.tdb.guesthouse.tdb_backend.roombooking.model.Booking;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select booking from Booking booking where booking.id = :bookingId")
	Optional<Booking> findByIdForUpdate(@Param("bookingId") UUID bookingId);
}
