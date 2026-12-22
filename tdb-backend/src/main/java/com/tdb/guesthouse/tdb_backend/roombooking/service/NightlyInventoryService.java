package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tdb.guesthouse.tdb_backend.roombooking.api.NightlyInventoryRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.NightlyInventoryResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.NightlyRoomInventory;
import com.tdb.guesthouse.tdb_backend.roombooking.model.RoomType;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.NightlyRoomInventoryRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.RoomTypeRepository;

@Service
public class NightlyInventoryService {

	private final RoomTypeRepository roomTypeRepository;
	private final NightlyRoomInventoryRepository inventoryRepository;

	public NightlyInventoryService(
			RoomTypeRepository roomTypeRepository,
			NightlyRoomInventoryRepository inventoryRepository) {
		this.roomTypeRepository = roomTypeRepository;
		this.inventoryRepository = inventoryRepository;
	}

	@Transactional
	public NightlyInventoryResponse create(
			UUID guestHouseId, UUID roomTypeId, NightlyInventoryRequest request) {
		RoomType roomType = roomTypeRepository.findByIdAndGuestHouse_Id(roomTypeId, guestHouseId)
				.orElseThrow(() -> RoomBookingException.notFound(
						"ROOM_TYPE_NOT_FOUND", "The room type was not found in the guest house"));
		if (inventoryRepository.existsByRoomType_IdAndStayDate(roomTypeId, request.stayDate())) {
			throw RoomBookingException.conflict(
					"NIGHTLY_INVENTORY_ALREADY_EXISTS", "Nightly inventory already exists for this room type and date");
		}

		NightlyRoomInventory inventory = inventoryRepository.save(new NightlyRoomInventory(
				roomType, request.stayDate(), request.checkInTime(), request.totalRooms()));
		return response(inventory);
	}

	@Transactional(readOnly = true)
	public NightlyInventoryResponse get(UUID guestHouseId, UUID roomTypeId, java.time.LocalDate stayDate) {
		NightlyRoomInventory inventory = inventoryRepository
				.findByRoomType_IdAndRoomType_GuestHouse_IdAndStayDate(roomTypeId, guestHouseId, stayDate)
				.orElseThrow(() -> RoomBookingException.notFound(
						"NIGHTLY_INVENTORY_NOT_FOUND", "Nightly inventory was not found"));
		return response(inventory);
	}

	private NightlyInventoryResponse response(NightlyRoomInventory inventory) {
		RoomType roomType = inventory.getRoomType();
		return new NightlyInventoryResponse(
				inventory.getId(),
				roomType.getGuestHouse().getId(),
				roomType.getGuestHouse().getName(),
				roomType.getId(),
				roomType.getName(),
				inventory.getStayDate(),
				inventory.getCheckInTime(),
				inventory.getTotalRooms(),
				inventory.getAvailableRooms());
	}
}
