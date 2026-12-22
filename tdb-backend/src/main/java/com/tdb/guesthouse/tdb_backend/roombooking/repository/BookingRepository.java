package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tdb.guesthouse.tdb_backend.roombooking.model.Booking;

public interface BookingRepository extends JpaRepository<Booking, UUID> {
}
