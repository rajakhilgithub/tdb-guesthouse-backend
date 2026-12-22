package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouseCodeAllocator;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.GuestHouseCodeAllocatorRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.GuestHouseRepository;

@Service
public class GuestHouseService {

	private static final long MAX_CODE_SEQUENCE = 99_999_999L;

	private final GuestHouseRepository guestHouseRepository;
	private final GuestHouseCodeAllocatorRepository codeAllocatorRepository;

	public GuestHouseService(
			GuestHouseRepository guestHouseRepository,
			GuestHouseCodeAllocatorRepository codeAllocatorRepository) {
		this.guestHouseRepository = guestHouseRepository;
		this.codeAllocatorRepository = codeAllocatorRepository;
	}

	@Transactional
	public GuestHouseResponse create(GuestHouseRequest request) {
		GuestHouseCodeAllocator allocator = codeAllocatorRepository.findForUpdate()
				.orElseThrow(() -> new IllegalStateException("Guest-house code allocator is not initialized"));
		if (allocator.getLastSequence() >= MAX_CODE_SEQUENCE) {
			throw RoomBookingException.conflict(
					"GUEST_HOUSE_CODE_EXHAUSTED", "No guest-house codes remain in the configured format");
		}
		allocator.allocateNext();
		String code = "GH" + String.format(Locale.ROOT, "%08d", allocator.getLastSequence());
		GuestHouse guestHouse = guestHouseRepository.saveAndFlush(new GuestHouse(request.name(), code));
		return new GuestHouseResponse(guestHouse.getId(), guestHouse.getName(), guestHouse.getCode());
	}
}
