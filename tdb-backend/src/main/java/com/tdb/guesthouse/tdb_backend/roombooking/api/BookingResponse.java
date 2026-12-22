package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

public record BookingResponse(
		UUID bookingId,
		UUID guestHouseId,
		String guestHouseName,
		String guestHouseCode,
		UUID roomTypeId,
		String roomTypeName,
		LocalDate stayDate,
		LocalTime checkInTime,
		int roomCount,
		String devoteeName,
		String devoteePhone,
		String receiptNumber) {
}
