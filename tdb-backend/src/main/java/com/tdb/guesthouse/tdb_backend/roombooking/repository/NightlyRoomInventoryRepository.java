package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tdb.guesthouse.tdb_backend.roombooking.model.NightlyRoomInventory;

public interface NightlyRoomInventoryRepository extends JpaRepository<NightlyRoomInventory, UUID> {

	boolean existsByRoomType_IdAndStayDate(UUID roomTypeId, LocalDate stayDate);

	Optional<NightlyRoomInventory> findByRoomType_IdAndStayDate(UUID roomTypeId, LocalDate stayDate);

	Optional<NightlyRoomInventory> findByRoomType_IdAndRoomType_GuestHouse_IdAndStayDate(
			UUID roomTypeId, UUID guestHouseId, LocalDate stayDate);

	@Query("""
			select inventory.id from NightlyRoomInventory inventory
			where inventory.roomType.id = :roomTypeId
			  and inventory.roomType.guestHouse.id = :guestHouseId
			  and inventory.stayDate = :stayDate
			""")
	Optional<UUID> findScopedId(@Param("roomTypeId") UUID roomTypeId, @Param("guestHouseId") UUID guestHouseId,
			@Param("stayDate") LocalDate stayDate);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update NightlyRoomInventory inventory
			set inventory.availableRooms = inventory.availableRooms - :roomCount
			where inventory.id = :inventoryId and inventory.availableRooms >= :roomCount
			""")
	int reserveRooms(@Param("inventoryId") UUID inventoryId, @Param("roomCount") int roomCount);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update NightlyRoomInventory inventory
			set inventory.availableRooms = inventory.availableRooms + :roomCount
			where inventory.id = :inventoryId and inventory.availableRooms <= inventory.totalRooms - :roomCount
			""")
	int restoreRooms(@Param("inventoryId") UUID inventoryId, @Param("roomCount") int roomCount);

	@EntityGraph(attributePaths = { "roomType", "roomType.guestHouse" })
	Optional<NightlyRoomInventory> findForBookingById(UUID id);
}
