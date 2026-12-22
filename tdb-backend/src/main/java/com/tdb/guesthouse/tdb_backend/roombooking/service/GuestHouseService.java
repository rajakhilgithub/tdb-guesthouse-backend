package com.tdb.guesthouse.tdb_backend.roombooking.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouse;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.GuestHouseRepository;

@Service
public class GuestHouseService {

	private final GuestHouseRepository guestHouseRepository;

	public GuestHouseService(GuestHouseRepository guestHouseRepository) {
		this.guestHouseRepository = guestHouseRepository;
	}

	@Transactional
	public GuestHouseResponse create(GuestHouseRequest request) {
		GuestHouse guestHouse = guestHouseRepository.save(new GuestHouse(request.name()));
		return new GuestHouseResponse(guestHouse.getId(), guestHouse.getName());
	}
}
