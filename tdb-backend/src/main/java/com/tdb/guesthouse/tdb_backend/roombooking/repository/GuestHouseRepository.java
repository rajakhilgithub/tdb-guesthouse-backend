package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouse;

public interface GuestHouseRepository extends JpaRepository<GuestHouse, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select guestHouse from GuestHouse guestHouse where guestHouse.id = :guestHouseId")
	Optional<GuestHouse> findByIdForReceiptInitialization(@Param("guestHouseId") UUID guestHouseId);
}
