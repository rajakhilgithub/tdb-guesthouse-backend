package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.util.UUID;

public record GuestHouseResponse(UUID id, String name, String code) {
}
