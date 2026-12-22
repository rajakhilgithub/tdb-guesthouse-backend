package com.tdb.guesthouse.tdb_backend.roombooking.api;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.GetMapping;

import jakarta.validation.Valid;

import com.tdb.guesthouse.tdb_backend.roombooking.service.NightlyInventoryService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.RoomTypeService;

@RestController
@RequestMapping("/api/v1/guest-houses/{guestHouseId}/room-types")
public class RoomTypeController {

	private final RoomTypeService roomTypeService;
	private final NightlyInventoryService inventoryService;

	public RoomTypeController(RoomTypeService roomTypeService, NightlyInventoryService inventoryService) {
		this.roomTypeService = roomTypeService;
		this.inventoryService = inventoryService;
	}

	@PostMapping
	public ResponseEntity<RoomTypeResponse> create(
			@PathVariable UUID guestHouseId,
			@Valid @RequestBody RoomTypeRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(roomTypeService.create(guestHouseId, request));
	}

	@PostMapping("/{roomTypeId}/nights")
	public ResponseEntity<NightlyInventoryResponse> createNightlyInventory(
			@PathVariable UUID guestHouseId,
			@PathVariable UUID roomTypeId,
			@Valid @RequestBody NightlyInventoryRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(inventoryService.create(guestHouseId, roomTypeId, request));
	}

	@GetMapping("/{roomTypeId}/nights/{stayDate}")
	public NightlyInventoryResponse getNightlyInventory(
			@PathVariable UUID guestHouseId,
			@PathVariable UUID roomTypeId,
			@PathVariable java.time.LocalDate stayDate) {
		return inventoryService.get(guestHouseId, roomTypeId, stayDate);
	}
}
