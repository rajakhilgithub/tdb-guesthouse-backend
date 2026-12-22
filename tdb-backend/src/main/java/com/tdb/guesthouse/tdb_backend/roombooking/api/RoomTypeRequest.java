package com.tdb.guesthouse.tdb_backend.roombooking.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RoomTypeRequest(
		@NotBlank @Size(max = 100) String name) {
}
