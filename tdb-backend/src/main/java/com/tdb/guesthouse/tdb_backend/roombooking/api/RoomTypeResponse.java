package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.util.UUID;

public record RoomTypeResponse(UUID id, String name, UUID guestHouseId, String guestHouseName) {
}
