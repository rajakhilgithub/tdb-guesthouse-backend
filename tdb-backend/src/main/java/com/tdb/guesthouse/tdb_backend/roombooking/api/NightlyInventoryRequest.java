package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.time.LocalDate;
import java.time.LocalTime;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record NightlyInventoryRequest(
		@NotNull LocalDate stayDate,
		@NotNull LocalTime checkInTime,
		@Positive int totalRooms) {
}
