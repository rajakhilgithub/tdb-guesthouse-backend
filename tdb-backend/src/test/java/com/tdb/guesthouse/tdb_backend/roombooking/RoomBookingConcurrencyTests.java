package com.tdb.guesthouse.tdb_backend.roombooking;

import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertAvailability;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertCompletedKeys;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertDatabase;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertSameKeyBurst;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertTenRoomBurst;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.book;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createHouse;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createNight;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createRoomType;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.sendTogether;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.successfulBookings;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Exchange;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Night;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Reply;

@SpringBootTest
@AutoConfigureMockMvc
@Timeout(75)
class RoomBookingConcurrencyTests {

	private static final LocalDate STAY_DATE = LocalDate.of(2027, 5, 2);

	private Exchange exchange;

	@Autowired
	void configureMockMvc(MockMvc mvc) {
		exchange = ConcurrentBookingRequests.mockMvcExchange(mvc);
	}

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void fiftyRequestsShareTenRooms() throws Exception {
		Night night = createInventory(10);
		assertAvailability(exchange, night, 10);
		List<Reply> replies = sendTogether(IntStream.range(0, 50)
				.<Callable<Reply>>mapToObj(index -> () -> book(exchange, night, 1)).toList());
		assertTenRoomBurst("Single instance", replies, jdbc, night, exchange);
	}

	@Test
	void fiftyRequestsWithTheSameKeyCreateOneBooking() throws Exception {
		Night night = createInventory(10);
		String key = UUID.randomUUID().toString();
		List<Reply> replies = sendTogether(IntStream.range(0, 50)
				.<Callable<Reply>>mapToObj(index -> () -> book(exchange, night, 1, key)).toList());
		assertSameKeyBurst("Single instance", replies, jdbc, night, key, 50, exchange);
	}

	@Test
	void concurrentRequestsWithTheSameKeyAndDifferentQuantitiesConflict() throws Exception {
		Night night = createInventory(10);
		String key = UUID.randomUUID().toString();
		List<Reply> replies = sendTogether(List.of(() -> book(exchange, night, 1, key),
				() -> book(exchange, night, 2, key)));
		assertEquals(List.of(201, 409), replies.stream().map(Reply::status).sorted().toList());
		Reply conflict = replies.stream().filter(reply -> reply.status() == 409).findFirst().orElseThrow();
		assertEquals("IDEMPOTENCY_CONFLICT", conflict.body().path("code").asText());
		Reply created = replies.stream().filter(reply -> reply.status() == 201).findFirst().orElseThrow();
		int quantity = created.body().path("roomCount").asInt();
		UUID bookingId = UUID.fromString(created.body().path("bookingId").asText());
		assertDatabase(jdbc, night, Map.of(bookingId, quantity), 10 - quantity);
		assertCompletedKeys(jdbc, night, 1);
		assertAvailability(exchange, night, 10 - quantity);
	}

	@Test
	void onlyOneRequestReservesTheLastRoom() throws Exception {
		Night night = createInventory(1);
		List<Reply> replies = sendTogether(List.of(() -> book(exchange, night, 1),
				() -> book(exchange, night, 1)));
		assertOneRoomBooked(replies, night);
	}

	@Test
	void competingQuantitiesAreReservedInFull() throws Exception {
		Night night = createInventory(5);
		List<Reply> replies = sendTogether(IntStream.of(2, 3, 4)
				.<Callable<Reply>>mapToObj(quantity -> () -> book(exchange, night, quantity)).toList());
		Map<UUID, Integer> bookings = successfulBookings(replies, night);
		List<Integer> bookedQuantities = bookings.values().stream().sorted().toList();
		assertTrue(bookedQuantities.equals(List.of(2, 3)) || bookedQuantities.equals(List.of(4)),
				() -> "Unexpected successful quantities " + bookedQuantities);
		int remaining = bookedQuantities.equals(List.of(4)) ? 1 : 0;
		assertDatabase(jdbc, night, bookings, remaining);
		assertAvailability(exchange, night, remaining);
	}

	@Test
	void differentRoomTypesAndDatesHaveIndependentCapacity() throws Exception {
		UUID houseId = createHouse(exchange);
		UUID standard = createRoomType(exchange, houseId, "Standard");
		UUID deluxe = createRoomType(exchange, houseId, "Deluxe");
		List<Night> nights = List.of(createNight(exchange, houseId, standard, STAY_DATE, 1),
				createNight(exchange, houseId, standard, STAY_DATE.plusDays(1), 1),
				createNight(exchange, houseId, deluxe, STAY_DATE, 1));
		List<Callable<Reply>> requests = new ArrayList<>();
		for (Night night : nights) {
			requests.add(() -> book(exchange, night, 1));
			requests.add(() -> book(exchange, night, 1));
		}
		List<Reply> replies = sendTogether(requests);
		for (int index = 0; index < nights.size(); index++) {
			int firstReply = index * 2;
			assertOneRoomBooked(replies.subList(firstReply, firstReply + 2), nights.get(index));
		}
	}

	private Night createInventory(int rooms) throws Exception {
		UUID houseId = createHouse(exchange);
		UUID typeId = createRoomType(exchange, houseId, "Standard");
		return createNight(exchange, houseId, typeId, STAY_DATE, rooms);
	}

	private void assertOneRoomBooked(List<Reply> replies, Night night) throws Exception {
		Map<UUID, Integer> bookings = successfulBookings(replies, night);
		assertEquals(1, bookings.size());
		assertEquals(1, assertDatabase(jdbc, night, bookings, 0));
		assertAvailability(exchange, night, 0);
	}

}
