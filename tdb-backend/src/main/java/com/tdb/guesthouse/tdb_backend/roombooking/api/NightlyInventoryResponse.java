package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

public record NightlyInventoryResponse(
		UUID id,
		UUID guestHouseId,
		String guestHouseName,
		UUID roomTypeId,
		String roomTypeName,
		LocalDate stayDate,
		LocalTime checkInTime,
		int totalRooms,
		long remainingRooms) {
}
