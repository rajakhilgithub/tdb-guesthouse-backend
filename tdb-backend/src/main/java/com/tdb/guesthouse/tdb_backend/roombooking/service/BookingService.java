package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.Booking;
import com.tdb.guesthouse.tdb_backend.roombooking.model.NightlyRoomInventory;
import com.tdb.guesthouse.tdb_backend.roombooking.model.RoomType;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.BookingRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.NightlyRoomInventoryRepository;

@Service
public class BookingService {

	private final NightlyRoomInventoryRepository inventoryRepository;
	private final BookingRepository bookingRepository;

	public BookingService(
			NightlyRoomInventoryRepository inventoryRepository,
			BookingRepository bookingRepository) {
		this.inventoryRepository = inventoryRepository;
		this.bookingRepository = bookingRepository;
	}

	@Transactional
	public BookingResponse create(UUID guestHouseId, BookingRequest request) {
		UUID inventoryId = inventoryRepository.findScopedId(request.roomTypeId(), guestHouseId, request.stayDate())
				.orElseThrow(() -> RoomBookingException.notFound(
						"NIGHTLY_INVENTORY_NOT_FOUND", "Nightly inventory was not found"));
		int affectedRows = inventoryRepository.reserveRooms(inventoryId, request.roomCount());
		if (affectedRows == 0) {
			throw RoomBookingException.conflict(
					"INSUFFICIENT_CAPACITY", "The requested room count exceeds remaining availability");
		}
		if (affectedRows != 1) {
			throw new IllegalStateException("A reservation must update exactly one inventory row");
		}

		NightlyRoomInventory inventory = inventoryRepository.findForBookingById(inventoryId)
				.orElseThrow(() -> new IllegalStateException("Reserved inventory could not be loaded"));
		Booking booking = bookingRepository.saveAndFlush(new Booking(
				inventory, request.roomCount(), request.devoteeName(), request.devoteePhone()));
		return response(booking);
	}

	@Transactional(readOnly = true)
	public BookingResponse get(UUID bookingId) {
		Booking booking = bookingRepository.findById(bookingId)
				.orElseThrow(() -> RoomBookingException.notFound(
						"BOOKING_NOT_FOUND", "The booking was not found"));
		return response(booking);
	}

	private BookingResponse response(Booking booking) {
		NightlyRoomInventory inventory = booking.getNightlyInventory();
		RoomType roomType = inventory.getRoomType();
		return new BookingResponse(
				booking.getId(),
				roomType.getGuestHouse().getId(),
				roomType.getGuestHouse().getName(),
				roomType.getId(),
				roomType.getName(),
				inventory.getStayDate(),
				inventory.getCheckInTime(),
				booking.getRoomCount(),
				booking.getDevoteeName(),
				booking.getDevoteePhone());
	}
}
