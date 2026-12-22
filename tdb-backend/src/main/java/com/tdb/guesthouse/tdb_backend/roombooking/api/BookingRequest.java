package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record BookingRequest(
		@NotNull UUID roomTypeId,
		@NotNull LocalDate stayDate,
		@Positive int roomCount,
		@NotBlank @Size(max = 100) String devoteeName,
		@NotBlank @Size(max = 32) String devoteePhone) {
}
