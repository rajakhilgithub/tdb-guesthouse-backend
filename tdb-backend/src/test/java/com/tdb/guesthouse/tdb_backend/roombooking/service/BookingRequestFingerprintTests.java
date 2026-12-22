package com.tdb.guesthouse.tdb_backend.roombooking.service;

import static com.tdb.guesthouse.tdb_backend.roombooking.service.BookingRequestFingerprint.of;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tdb.guesthouse.tdb_backend.roombooking.api.BookingRequest;

class BookingRequestFingerprintTests {

	private static final UUID HOUSE = new UUID(0, 1);
	private static final UUID TYPE = new UUID(0, 2);
	private static final LocalDate DATE = LocalDate.of(2027, 3, 10);
	private static final String NAME = "Test Devotee";
	private static final String PHONE = "0123456789";
	private static final BookingRequest REQUEST = new BookingRequest(TYPE, DATE, 2, NAME, PHONE);

	@Test
	void pinsTheCanonicalBusinessFieldsIndependentlyOfJsonFormatting() throws Exception {
		var retry = new ObjectMapper().findAndRegisterModules().readValue("""
				{
				  "devoteePhone": " 0123456789 ", "roomCount": 2, "stayDate": "2027-03-10",
				  "devoteeName": " Test Devotee ", "roomTypeId": "00000000-0000-0000-0000-000000000002"
				}
				""", BookingRequest.class);
		String expected = "b56b5873b885926a45bcad808a47c3b6f781d604fbea26d3b6bfc90441cc7eed";
		assertEquals(expected, of(HOUSE, REQUEST));
		assertEquals(expected, of(HOUSE, retry));
	}

	@Test
	void eachBusinessFieldParticipatesInTheFingerprint() {
		String original = of(HOUSE, REQUEST);
		assertAll(
				() -> assertNotEquals(original, of(new UUID(0, 3), REQUEST)),
				() -> assertNotEquals(original, of(HOUSE, new BookingRequest(new UUID(0, 3), DATE, 2, NAME, PHONE))),
				() -> assertNotEquals(original, of(HOUSE, new BookingRequest(TYPE, DATE.plusDays(1), 2, NAME, PHONE))),
				() -> assertNotEquals(original, of(HOUSE, new BookingRequest(TYPE, DATE, 3, NAME, PHONE))),
				() -> assertNotEquals(original, of(HOUSE, new BookingRequest(TYPE, DATE, 2, "test Devotee", PHONE))),
				() -> assertNotEquals(original, of(HOUSE, new BookingRequest(TYPE, DATE, 2, NAME, "123456789"))));
	}
}
