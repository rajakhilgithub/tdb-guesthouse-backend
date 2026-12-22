package com.tdb.guesthouse.tdb_backend.roombooking;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.api.NightlyInventoryRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.RoomTypeRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.BookingRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.GuestHouseRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.NightlyRoomInventoryRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.service.BookingService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.NightlyInventoryService;
import com.tdb.guesthouse.tdb_backend.roombooking.service.RoomBookingException;

@SpringBootTest
@AutoConfigureMockMvc
class RoomBookingApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private BookingService bookingService;

	@Autowired
	private BookingRepository bookingRepository;

	@Autowired
	private GuestHouseRepository guestHouseRepository;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Clock clock;

	@Autowired
	private NightlyRoomInventoryRepository inventoryRepository;

	@Autowired
	private NightlyInventoryService inventoryService;

	@Test
	void createsMultipleGuestHousesWithDistinctIdentifiers() throws Exception {
		UUID firstId = createGuestHouse("First Guest House");
		UUID secondId = createGuestHouse("Second Guest House");

		assertNotNull(firstId);
		assertNotNull(secondId);
		assertNotEquals(firstId, secondId);
	}

	@Test
	void assignsUniqueStableCodesAndReturnsThemWhenCreatingGuestHouses() throws Exception {
		JsonNode firstResponse = createGuestHouseResponse("First Coded House");
		JsonNode secondResponse = createGuestHouseResponse("Second Coded House");
		String firstCode = firstResponse.get("code").asText();
		String secondCode = secondResponse.get("code").asText();
		UUID firstId = UUID.fromString(firstResponse.get("id").asText());

		assertTrue(firstCode.matches("GH[0-9]{8}"));
		assertTrue(secondCode.matches("GH[0-9]{8}"));
		assertNotEquals(firstCode, secondCode);
		assertEquals(firstCode, guestHouseRepository.findById(firstId).orElseThrow().getCode());
	}

	@Test
	void createsMultipleRoomTypesPerGuestHouseAndAllowsNamesAcrossGuestHouses() throws Exception {
		UUID firstHouse = createGuestHouse("First Guest House");
		UUID secondHouse = createGuestHouse("Second Guest House");

		createRoomType(firstHouse, "Standard");
		createRoomType(firstHouse, "Deluxe");
		createRoomType(secondHouse, "Standard");
	}

	@Test
	void rejectsDuplicateRoomTypeNameWithinGuestHouse() throws Exception {
		UUID guestHouseId = createGuestHouse("Duplicate Test House");
		createRoomType(guestHouseId, "Standard");

		mockMvc.perform(post("/api/v1/guest-houses/{guestHouseId}/room-types", guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new RoomTypeRequest(" standard "))))
			.andExpect(status().isConflict());
	}

	@Test
	void rejectsRoomTypeCreationForUnknownGuestHouse() throws Exception {
		MvcResult result = mockMvc.perform(post("/api/v1/guest-houses/{guestHouseId}/room-types", UUID.randomUUID())
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new RoomTypeRequest("Standard"))))
			.andExpect(status().isNotFound())
			.andReturn();
		assertCommonError(result, 404, "GUEST_HOUSE_NOT_FOUND");
	}

	@Test
	void createsNightlyInventoryAndRejectsDuplicateOrMismatchedRoomType() throws Exception {
		UUID firstHouse = createGuestHouse("Inventory House");
		UUID secondHouse = createGuestHouse("Other Inventory House");
		UUID roomTypeId = createRoomType(firstHouse, "Standard");
		NightlyInventoryRequest request = new NightlyInventoryRequest(
				LocalDate.of(2027, 1, 15), LocalTime.of(14, 0), 8);

		MvcResult result = mockMvc.perform(post(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights", firstHouse, roomTypeId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(request)))
			.andExpect(status().isCreated())
			.andReturn();
		JsonNode response = objectMapper.readTree(result.getResponse().getContentAsByteArray());
		assertEquals(8, response.get("totalRooms").asInt());
		assertEquals(8, response.get("remainingRooms").asInt());

		MvcResult duplicateResult = mockMvc.perform(post(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights", firstHouse, roomTypeId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(request)))
			.andExpect(status().isConflict())
			.andReturn();
		assertCommonError(duplicateResult, 409, "NIGHTLY_INVENTORY_ALREADY_EXISTS");

		MvcResult ownershipResult = mockMvc.perform(post(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights", secondHouse, roomTypeId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(request)))
			.andExpect(status().isNotFound())
			.andReturn();
		assertCommonError(ownershipResult, 404, "ROOM_TYPE_NOT_FOUND");
	}

	@Test
	void validationErrorsUseCommonJsonEnvelopeAndFieldDetails() throws Exception {
		MvcResult blankNameResult = mockMvc.perform(post("/api/v1/guest-houses")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"  \"}"))
			.andExpect(status().isBadRequest())
			.andReturn();
		JsonNode blankNameError = assertCommonError(blankNameResult, 400, "VALIDATION_ERROR");
		assertEquals("name", blankNameError.get("fieldErrors").get(0).get("field").asText());

		MvcResult longNameResult = mockMvc.perform(post("/api/v1/guest-houses")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new GuestHouseRequest("x".repeat(101)))))
			.andExpect(status().isBadRequest())
			.andReturn();
		JsonNode longNameError = assertCommonError(longNameResult, 400, "VALIDATION_ERROR");
		assertEquals("name", longNameError.get("fieldErrors").get(0).get("field").asText());
	}

	@Test
	void invalidCapacityAndMalformedDateTimeUseCommonJsonEnvelope() throws Exception {
		UUID guestHouseId = createGuestHouse("Validation Inventory House");
		UUID roomTypeId = createRoomType(guestHouseId, "Standard");
		MvcResult capacityResult = mockMvc.perform(post(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights", guestHouseId, roomTypeId)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"stayDate\":\"2027-01-15\",\"checkInTime\":\"14:00\",\"totalRooms\":0}"))
			.andExpect(status().isBadRequest())
			.andReturn();
		JsonNode capacityError = assertCommonError(capacityResult, 400, "VALIDATION_ERROR");
		assertEquals("totalRooms", capacityError.get("fieldErrors").get(0).get("field").asText());

		MvcResult missingDateResult = mockMvc.perform(post(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights", guestHouseId, roomTypeId)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"checkInTime\":\"14:00\",\"totalRooms\":2}"))
			.andExpect(status().isBadRequest())
			.andReturn();
		JsonNode missingDateError = assertCommonError(missingDateResult, 400, "VALIDATION_ERROR");
		assertEquals("stayDate", missingDateError.get("fieldErrors").get(0).get("field").asText());

		MvcResult dateResult = mockMvc.perform(post(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights", guestHouseId, roomTypeId)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"stayDate\":\"not-a-date\",\"checkInTime\":\"14:00\",\"totalRooms\":2}"))
			.andExpect(status().isBadRequest())
			.andReturn();
		assertCommonError(dateResult, 400, "MALFORMED_REQUEST");

		MvcResult timeResult = mockMvc.perform(post(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights", guestHouseId, roomTypeId)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"stayDate\":\"2027-01-15\",\"checkInTime\":\"not-a-time\",\"totalRooms\":2}"))
			.andExpect(status().isBadRequest())
			.andReturn();
		assertCommonError(timeResult, 400, "MALFORMED_REQUEST");
	}

	@Test
	void sequentialBookingUpdatesRemainingAndRejectsOverCapacityWithoutPersistence() throws Exception {
		UUID guestHouseId = createGuestHouse("Capacity House");
		UUID roomTypeId = createRoomType(guestHouseId, "Standard");
		LocalDate stayDate = LocalDate.of(2027, 2, 1);
		createNightlyInventory(guestHouseId, roomTypeId, stayDate, 8);

		BookingResponse booking = bookingService.create(guestHouseId,
				new BookingRequest(roomTypeId, stayDate, 2, "Test Devotee", "0123456789"));
		assertNotNull(booking.bookingId());
		assertEquals(guestHouseRepository.findById(guestHouseId).orElseThrow().getCode(), booking.guestHouseCode());
		assertTrue(booking.receiptNumber().matches("GH[0-9]{8}/[0-9]{4}-[0-9]{2}/000001"));
		assertEquals(6, inventoryRepository.findByRoomType_IdAndStayDate(roomTypeId, stayDate)
				.orElseThrow().getAvailableRooms());
		assertEquals(6L, inventoryService.get(guestHouseId, roomTypeId, stayDate).remainingRooms());

		long bookingCountBeforeRejection = bookingRepository.count();
		RoomBookingException exception = assertThrows(RoomBookingException.class, () ->
				bookingService.create(guestHouseId,
						new BookingRequest(roomTypeId, stayDate, 7, "Another Devotee", "0123456788")));
		assertEquals("INSUFFICIENT_CAPACITY", exception.getCode());
		assertEquals(bookingCountBeforeRejection, bookingRepository.count());
		assertEquals(6, inventoryRepository.findByRoomType_IdAndStayDate(roomTypeId, stayDate)
				.orElseThrow().getAvailableRooms());
		BookingResponse nextBooking = bookingService.create(guestHouseId,
				new BookingRequest(roomTypeId, stayDate, 1, "Another Devotee", "0123456788"));
		assertTrue(nextBooking.receiptNumber().endsWith("/000002"));
	}

	@Test
	void failedBookingRollsBackAvailabilityDecrement() throws Exception {
		UUID guestHouseId = createGuestHouse("Booking Rollback House");
		UUID roomTypeId = createRoomType(guestHouseId, "Standard");
		LocalDate stayDate = LocalDate.of(2027, 2, 2);
		createNightlyInventory(guestHouseId, roomTypeId, stayDate, 8);
		long bookingCountBeforeFailure = bookingRepository.count();

		assertThrows(RuntimeException.class, () -> bookingService.create(guestHouseId,
				new BookingRequest(roomTypeId, stayDate, 2, "x".repeat(101), "0123456789")));

		assertEquals(8, inventoryRepository.findByRoomType_IdAndStayDate(roomTypeId, stayDate)
				.orElseThrow().getAvailableRooms());
		assertEquals(bookingCountBeforeFailure, bookingRepository.count());
		LocalDate businessDate = LocalDate.now(clock);
		int financialYearStart = businessDate.getMonthValue() >= 4
				? businessDate.getYear() : businessDate.getYear() - 1;
		assertEquals(0, jdbc.queryForObject("""
				SELECT COUNT(*) FROM receipt_counters
				WHERE guest_house_id = ? AND financial_year_start = ?
				""", Integer.class, guestHouseId, financialYearStart));

		BookingResponse retry = bookingService.create(guestHouseId,
				new BookingRequest(roomTypeId, stayDate, 1, "Valid Devotee", "0123456789"));
		assertTrue(retry.receiptNumber().endsWith("/000001"));
	}

	@Test
	void bookingEndpointBooksMultipleRoomsAndReturnsSixRemaining() throws Exception {
		UUID guestHouseId = createGuestHouse("Booking API House");
		UUID roomTypeId = createRoomType(guestHouseId, "Standard");
		LocalDate stayDate = LocalDate.of(2027, 3, 10);
		createNightlyInventory(guestHouseId, roomTypeId, stayDate, 8);

		MvcResult bookingResult = mockMvc.perform(bookingPost(guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new BookingRequest(roomTypeId, stayDate, 2, "Test Devotee", "0123456789"))))
			.andExpect(status().isCreated())
			.andReturn();
		JsonNode booking = objectMapper.readTree(bookingResult.getResponse().getContentAsByteArray());
		assertEquals(2, booking.get("roomCount").asInt());
		assertEquals(guestHouseId.toString(), booking.get("guestHouseId").asText());
		String guestHouseCode = guestHouseRepository.findById(guestHouseId).orElseThrow().getCode();
		assertEquals(guestHouseCode, booking.get("guestHouseCode").asText());
		assertTrue(booking.get("receiptNumber").asText().matches(
				guestHouseCode + "/[0-9]{4}-[0-9]{2}/[0-9]{6}"));

		MvcResult inventoryResult = mockMvc.perform(get(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights/{stayDate}",
						guestHouseId, roomTypeId, stayDate))
			.andExpect(status().isOk())
			.andReturn();
		JsonNode inventory = objectMapper.readTree(inventoryResult.getResponse().getContentAsByteArray());
		assertEquals(8, inventory.get("totalRooms").asInt());
		assertEquals(6L, inventory.get("remainingRooms").asLong());

		long bookingCountBeforeRejection = bookingRepository.count();
		MvcResult overCapacityResult = mockMvc.perform(bookingPost(guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new BookingRequest(roomTypeId, stayDate, 7, "Another Devotee", "0123456788"))))
			.andExpect(status().isConflict())
			.andReturn();
		assertCommonError(overCapacityResult, 409, "INSUFFICIENT_CAPACITY");
		assertEquals(bookingCountBeforeRejection, bookingRepository.count());
		assertEquals(6L, inventoryService.get(guestHouseId, roomTypeId, stayDate).remainingRooms());
	}

	@Test
	void bookingEndpointRejectsMismatchedHouseAndMissingInventory() throws Exception {
		UUID firstHouse = createGuestHouse("First Booking House");
		UUID secondHouse = createGuestHouse("Second Booking House");
		UUID roomTypeId = createRoomType(firstHouse, "Standard");
		BookingRequest request = new BookingRequest(
				roomTypeId, LocalDate.of(2027, 3, 11), 1, "Test Devotee", "0123456789");

		MvcResult mismatchResult = mockMvc.perform(bookingPost(secondHouse)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(request)))
			.andExpect(status().isNotFound())
			.andReturn();
		assertCommonError(mismatchResult, 404, "NIGHTLY_INVENTORY_NOT_FOUND");

		MvcResult missingInventoryResult = mockMvc.perform(bookingPost(firstHouse)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(request)))
			.andExpect(status().isNotFound())
			.andReturn();
		assertCommonError(missingInventoryResult, 404, "NIGHTLY_INVENTORY_NOT_FOUND");
	}

	@Test
	void bookingValidationRejectsInvalidDevoteeAndRoomCountFields() throws Exception {
		UUID guestHouseId = createGuestHouse("Invalid Booking House");
		UUID roomTypeId = createRoomType(guestHouseId, "Standard");
		LocalDate stayDate = LocalDate.of(2027, 3, 12);
		createNightlyInventory(guestHouseId, roomTypeId, stayDate, 8);

		MvcResult blankPhoneResult = mockMvc.perform(bookingPost(guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new BookingRequest(roomTypeId, stayDate, 1, "Test Devotee", "  "))))
			.andExpect(status().isBadRequest())
			.andReturn();
		JsonNode blankPhoneError = assertCommonError(blankPhoneResult, 400, "VALIDATION_ERROR");
		assertEquals("devoteePhone", blankPhoneError.get("fieldErrors").get(0).get("field").asText());

		MvcResult longPhoneResult = mockMvc.perform(bookingPost(guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new BookingRequest(roomTypeId, stayDate, 1, "Test Devotee", "1".repeat(33)))))
			.andExpect(status().isBadRequest())
			.andReturn();
		JsonNode longPhoneError = assertCommonError(longPhoneResult, 400, "VALIDATION_ERROR");
		assertEquals("devoteePhone", longPhoneError.get("fieldErrors").get(0).get("field").asText());

		MvcResult blankNameResult = mockMvc.perform(bookingPost(guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new BookingRequest(roomTypeId, stayDate, 1, " ", "0123456789"))))
			.andExpect(status().isBadRequest())
			.andReturn();
		JsonNode blankNameError = assertCommonError(blankNameResult, 400, "VALIDATION_ERROR");
		assertEquals("devoteeName", blankNameError.get("fieldErrors").get(0).get("field").asText());

		MvcResult zeroCountResult = mockMvc.perform(bookingPost(guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"roomTypeId\":\"" + roomTypeId + "\",\"stayDate\":\"" + stayDate
						+ "\",\"roomCount\":0,\"devoteeName\":\"Test Devotee\",\"devoteePhone\":\"0123456789\"}"))
			.andExpect(status().isBadRequest())
			.andReturn();
		JsonNode zeroCountError = assertCommonError(zeroCountResult, 400, "VALIDATION_ERROR");
		assertEquals("roomCount", zeroCountError.get("fieldErrors").get(0).get("field").asText());
	}

	@Test
	void retrievesBookingByIdentifierAndReturnsNotFoundForUnknownIdentifier() throws Exception {
		UUID guestHouseId = createGuestHouse("Booking Lookup House");
		UUID roomTypeId = createRoomType(guestHouseId, "Deluxe");
		LocalDate stayDate = LocalDate.of(2027, 3, 13);
		createNightlyInventory(guestHouseId, roomTypeId, stayDate, 5);
		MvcResult createResult = mockMvc.perform(bookingPost(guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new BookingRequest(roomTypeId, stayDate, 1, "Lookup Devotee", "0123456789"))))
			.andExpect(status().isCreated())
			.andReturn();
		String bookingId = objectMapper.readTree(createResult.getResponse().getContentAsByteArray())
				.get("bookingId").asText();

		MvcResult getResult = mockMvc.perform(get("/api/v1/bookings/{bookingId}", bookingId))
			.andExpect(status().isOk())
			.andReturn();
		JsonNode booking = objectMapper.readTree(getResult.getResponse().getContentAsByteArray());
		assertEquals(bookingId, booking.get("bookingId").asText());
		assertEquals(guestHouseId.toString(), booking.get("guestHouseId").asText());
		assertEquals("Lookup Devotee", booking.get("devoteeName").asText());
		assertEquals("0123456789", booking.get("devoteePhone").asText());
		assertEquals(1, booking.get("roomCount").asInt());
		assertTrue(booking.hasNonNull("receiptNumber"));

		MvcResult missingResult = mockMvc.perform(get("/api/v1/bookings/{bookingId}", UUID.randomUUID()))
			.andExpect(status().isNotFound())
			.andReturn();
		assertCommonError(missingResult, 404, "BOOKING_NOT_FOUND");
	}

	@Test
	void retrievesNightlyAvailabilityScopedToGuestHouse() throws Exception {
		UUID guestHouseId = createGuestHouse("Availability House");
		UUID otherGuestHouseId = createGuestHouse("Other Availability House");
		UUID roomTypeId = createRoomType(guestHouseId, "Deluxe");
		LocalDate stayDate = LocalDate.of(2027, 3, 14);
		createNightlyInventory(guestHouseId, roomTypeId, stayDate, 8);
		mockMvc.perform(bookingPost(guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new BookingRequest(roomTypeId, stayDate, 3, "Availability Devotee", "0123456789"))))
			.andExpect(status().isCreated());

		MvcResult result = mockMvc.perform(get(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights/{stayDate}",
						guestHouseId, roomTypeId, stayDate))
			.andExpect(status().isOk())
			.andReturn();
		JsonNode inventory = objectMapper.readTree(result.getResponse().getContentAsByteArray());
		assertEquals(guestHouseId.toString(), inventory.get("guestHouseId").asText());
		assertEquals("Availability House", inventory.get("guestHouseName").asText());
		assertEquals(roomTypeId.toString(), inventory.get("roomTypeId").asText());
		assertEquals("Deluxe", inventory.get("roomTypeName").asText());
		assertEquals(stayDate.toString(), inventory.get("stayDate").asText());
		assertEquals(LocalTime.of(14, 0), LocalTime.parse(inventory.get("checkInTime").asText()));
		assertEquals(8, inventory.get("totalRooms").asInt());
		assertEquals(5L, inventory.get("remainingRooms").asLong());

		MvcResult mismatchResult = mockMvc.perform(get(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights/{stayDate}",
						otherGuestHouseId, roomTypeId, stayDate))
			.andExpect(status().isNotFound())
			.andReturn();
		assertCommonError(mismatchResult, 404, "NIGHTLY_INVENTORY_NOT_FOUND");

		MvcResult missingResult = mockMvc.perform(get(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights/{stayDate}",
						guestHouseId, UUID.randomUUID(), stayDate))
			.andExpect(status().isNotFound())
			.andReturn();
		assertCommonError(missingResult, 404, "NIGHTLY_INVENTORY_NOT_FOUND");
	}

	private MockHttpServletRequestBuilder bookingPost(UUID guestHouseId) {
		return post("/api/v1/guest-houses/{guestHouseId}/bookings", guestHouseId)
				.header("Idempotency-Key", UUID.randomUUID().toString());
	}

	private UUID createGuestHouse(String name) throws Exception {
		JsonNode response = createGuestHouseResponse(name);
		return UUID.fromString(response.get("id").asText());
	}

	private JsonNode createGuestHouseResponse(String name) throws Exception {
		MvcResult result = mockMvc.perform(post("/api/v1/guest-houses")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new GuestHouseRequest(name))))
			.andExpect(status().isCreated())
			.andReturn();
		JsonNode response = objectMapper.readTree(result.getResponse().getContentAsByteArray());
		assertEquals(name, response.get("name").asText());
		return response;
	}

	private UUID createRoomType(UUID guestHouseId, String name) throws Exception {
		MvcResult result = mockMvc.perform(post("/api/v1/guest-houses/{guestHouseId}/room-types", guestHouseId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(new RoomTypeRequest(name))))
			.andExpect(status().isCreated())
			.andReturn();
		JsonNode response = objectMapper.readTree(result.getResponse().getContentAsByteArray());
		assertEquals(name, response.get("name").asText());
		assertEquals(guestHouseId.toString(), response.get("guestHouseId").asText());
		return UUID.fromString(response.get("id").asText());
	}

	private void createNightlyInventory(UUID guestHouseId, UUID roomTypeId, LocalDate stayDate, int totalRooms)
			throws Exception {
		mockMvc.perform(post(
						"/api/v1/guest-houses/{guestHouseId}/room-types/{roomTypeId}/nights",
						guestHouseId, roomTypeId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsBytes(
						new NightlyInventoryRequest(stayDate, LocalTime.of(14, 0), totalRooms))))
			.andExpect(status().isCreated());
	}

	private JsonNode assertCommonError(MvcResult result, int statusCode, String code) throws Exception {
		JsonNode response = objectMapper.readTree(result.getResponse().getContentAsByteArray());
		assertEquals(statusCode, response.get("status").asInt());
		assertEquals(code, response.get("code").asText());
		assertNotNull(response.get("timestamp"));
		assertNotNull(response.get("message"));
		assertEquals(result.getRequest().getRequestURI(), response.get("path").asText());
		assertNotNull(response.get("fieldErrors"));
		return response;
	}
}
