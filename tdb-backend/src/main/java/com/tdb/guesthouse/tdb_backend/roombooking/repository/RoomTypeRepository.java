package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tdb.guesthouse.tdb_backend.roombooking.model.RoomType;

public interface RoomTypeRepository extends JpaRepository<RoomType, UUID> {

	boolean existsByGuestHouse_IdAndNormalizedName(UUID guestHouseId, String normalizedName);

	Optional<RoomType> findByIdAndGuestHouse_Id(UUID id, UUID guestHouseId);
}
