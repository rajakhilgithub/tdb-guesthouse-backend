package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.tdb.guesthouse.tdb_backend.roombooking.model.BookingStatus;

public record BookingDetailsResponse(
		@JsonUnwrapped BookingResponse booking,
		BookingStatus status,
		OffsetDateTime cancelledAt) {
}
