package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.util.Locale;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tdb.guesthouse.tdb_backend.roombooking.api.RoomTypeRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.RoomTypeResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.RoomType;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.GuestHouseRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.RoomTypeRepository;

@Service
public class RoomTypeService {

	private final GuestHouseRepository guestHouseRepository;
	private final RoomTypeRepository roomTypeRepository;

	public RoomTypeService(GuestHouseRepository guestHouseRepository, RoomTypeRepository roomTypeRepository) {
		this.guestHouseRepository = guestHouseRepository;
		this.roomTypeRepository = roomTypeRepository;
	}

	@Transactional
	public RoomTypeResponse create(UUID guestHouseId, RoomTypeRequest request) {
		GuestHouse guestHouse = guestHouseRepository.findById(guestHouseId)
				.orElseThrow(() -> RoomBookingException.notFound(
						"GUEST_HOUSE_NOT_FOUND", "The guest house was not found"));
		String normalizedName = request.name().trim().toLowerCase(Locale.ROOT);
		if (roomTypeRepository.existsByGuestHouse_IdAndNormalizedName(guestHouseId, normalizedName)) {
			throw RoomBookingException.conflict(
					"ROOM_TYPE_ALREADY_EXISTS", "A room type with this name already exists in the guest house");
		}

		RoomType roomType = roomTypeRepository.save(new RoomType(guestHouse, request.name()));
		return new RoomTypeResponse(roomType.getId(), roomType.getName(), guestHouse.getId(), guestHouse.getName());
	}
}
