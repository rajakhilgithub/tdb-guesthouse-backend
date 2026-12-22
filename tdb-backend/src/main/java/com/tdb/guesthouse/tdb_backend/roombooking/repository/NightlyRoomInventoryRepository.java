package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tdb.guesthouse.tdb_backend.roombooking.model.NightlyRoomInventory;

public interface NightlyRoomInventoryRepository extends JpaRepository<NightlyRoomInventory, UUID> {

	boolean existsByRoomType_IdAndStayDate(UUID roomTypeId, LocalDate stayDate);

	Optional<NightlyRoomInventory> findByRoomType_IdAndStayDate(UUID roomTypeId, LocalDate stayDate);

	Optional<NightlyRoomInventory> findByRoomType_IdAndRoomType_GuestHouse_IdAndStayDate(
			UUID roomTypeId, UUID guestHouseId, LocalDate stayDate);
}
