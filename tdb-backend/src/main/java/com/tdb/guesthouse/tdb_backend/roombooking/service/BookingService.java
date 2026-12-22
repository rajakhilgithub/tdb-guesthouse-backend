package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingDetailsResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.Booking;
import com.tdb.guesthouse.tdb_backend.roombooking.model.BookingStatus;
import com.tdb.guesthouse.tdb_backend.roombooking.model.NightlyRoomInventory;
import com.tdb.guesthouse.tdb_backend.roombooking.model.RoomType;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.BookingRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.NightlyRoomInventoryRepository;

@Service
public class BookingService {

	private final NightlyRoomInventoryRepository inventoryRepository;
	private final BookingRepository bookingRepository;
	private final ReceiptNumberService receiptNumbers;
	private final Clock clock;

	public BookingService(
			NightlyRoomInventoryRepository inventoryRepository,
			BookingRepository bookingRepository,
			ReceiptNumberService receiptNumbers,
			Clock clock) {
		this.inventoryRepository = inventoryRepository;
		this.bookingRepository = bookingRepository;
		this.receiptNumbers = receiptNumbers;
		this.clock = clock;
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
		Instant createdAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
		String receiptNumber = receiptNumbers.allocate(
				inventory.getRoomType().getGuestHouse().getId(), createdAt);
		Booking booking = bookingRepository.saveAndFlush(new Booking(
				inventory, request.roomCount(), request.devoteeName(), request.devoteePhone(), createdAt, receiptNumber));
		return response(booking);
	}

	@Transactional(readOnly = true)
	public BookingDetailsResponse get(UUID bookingId) {
		Booking booking = bookingRepository.findById(bookingId)
				.orElseThrow(() -> RoomBookingException.notFound(
						"BOOKING_NOT_FOUND", "The booking was not found"));
		return details(booking);
	}

	@Transactional
	public BookingDetailsResponse cancel(UUID bookingId) {
		Booking booking = bookingRepository.findByIdForUpdate(bookingId)
				.orElseThrow(() -> RoomBookingException.notFound(
						"BOOKING_NOT_FOUND", "The booking was not found"));
		if (booking.getStatus() == BookingStatus.CANCELLED) {
			return details(booking);
		}

		NightlyRoomInventory inventory = booking.getNightlyInventory();
		Instant checkIn = inventory.getStayDate().atTime(inventory.getCheckInTime()).atZone(clock.getZone()).toInstant();
		Instant now = clock.instant();
		if (!now.isBefore(checkIn)) {
			throw RoomBookingException.conflict("CANCELLATION_WINDOW_CLOSED", "Scheduled check-in has been reached");
		}
		if (inventoryRepository.restoreRooms(inventory.getId(), booking.getRoomCount()) != 1) {
			throw new IllegalStateException("Booking inventory could not be restored");
		}

		// The bulk update clears managed entities, but the booking lock remains held by this transaction.
		Booking managedBooking = bookingRepository.findById(bookingId)
				.orElseThrow(() -> new IllegalStateException("Locked booking could not be loaded"));
		managedBooking.cancel(now.truncatedTo(ChronoUnit.MICROS));
		bookingRepository.flush();
		return details(managedBooking);
	}

	private BookingDetailsResponse details(Booking booking) {
		Instant cancelledAt = booking.getCancelledAt();
		return new BookingDetailsResponse(response(booking), booking.getStatus(),
				cancelledAt == null ? null : OffsetDateTime.ofInstant(cancelledAt, clock.getZone()));
	}

	private BookingResponse response(Booking booking) {
		NightlyRoomInventory inventory = booking.getNightlyInventory();
		RoomType roomType = inventory.getRoomType();
		return new BookingResponse(
				booking.getId(),
				roomType.getGuestHouse().getId(),
				roomType.getGuestHouse().getName(),
				roomType.getGuestHouse().getCode(),
				roomType.getId(),
				roomType.getName(),
				inventory.getStayDate(),
				inventory.getCheckInTime(),
				booking.getRoomCount(),
				booking.getDevoteeName(),
				booking.getDevoteePhone(),
				booking.getReceiptNumber());
	}
}
