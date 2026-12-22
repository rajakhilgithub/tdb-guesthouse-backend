package com.tdb.guesthouse.tdb_backend.roombooking;

import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertAvailability;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertDatabase;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertTenRoomBurst;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.book;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createHouse;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createNight;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createRoomType;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.sendTogether;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.successfulBookings;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Night;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Reply;

@SpringBootTest
@AutoConfigureMockMvc
@Timeout(75)
class RoomBookingConcurrencyTests {

	private static final LocalDate STAY_DATE = LocalDate.of(2027, 5, 2);

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void fiftyRequestsShareTenRooms() throws Exception {
		Night night = createInventory(10);
		assertAvailability(this::exchange, night, 10);
		List<Reply> replies = sendTogether(IntStream.range(0, 50)
				.<Callable<Reply>>mapToObj(index -> () -> book(this::exchange, night, 1)).toList());
		assertTenRoomBurst("Single instance", replies, jdbc, night, this::exchange);
	}

	@Test
	void onlyOneRequestReservesTheLastRoom() throws Exception {
		Night night = createInventory(1);
		List<Reply> replies = sendTogether(List.of(() -> book(this::exchange, night, 1),
				() -> book(this::exchange, night, 1)));
		assertOneRoomBooked(replies, night);
	}

	@Test
	void competingQuantitiesAreReservedInFull() throws Exception {
		Night night = createInventory(5);
		List<Reply> replies = sendTogether(IntStream.of(2, 3, 4)
				.<Callable<Reply>>mapToObj(quantity -> () -> book(this::exchange, night, quantity)).toList());
		Map<UUID, Integer> bookings = successfulBookings(replies, night);
		List<Integer> bookedQuantities = bookings.values().stream().sorted().toList();
		assertTrue(bookedQuantities.equals(List.of(2, 3)) || bookedQuantities.equals(List.of(4)),
				() -> "Unexpected successful quantities " + bookedQuantities);
		int remaining = bookedQuantities.equals(List.of(4)) ? 1 : 0;
		assertDatabase(jdbc, night, bookings, remaining);
		assertAvailability(this::exchange, night, remaining);
	}

	@Test
	void differentRoomTypesAndDatesHaveIndependentCapacity() throws Exception {
		UUID houseId = createHouse(this::exchange);
		UUID standard = createRoomType(this::exchange, houseId, "Standard");
		UUID deluxe = createRoomType(this::exchange, houseId, "Deluxe");
		List<Night> nights = List.of(createNight(this::exchange, houseId, standard, STAY_DATE, 1),
				createNight(this::exchange, houseId, standard, STAY_DATE.plusDays(1), 1),
				createNight(this::exchange, houseId, deluxe, STAY_DATE, 1));
		List<Callable<Reply>> requests = new ArrayList<>();
		for (Night night : nights) {
			requests.add(() -> book(this::exchange, night, 1));
			requests.add(() -> book(this::exchange, night, 1));
		}
		List<Reply> replies = sendTogether(requests);
		for (int index = 0; index < nights.size(); index++) {
			int firstReply = index * 2;
			assertOneRoomBooked(replies.subList(firstReply, firstReply + 2), nights.get(index));
		}
	}

	private Night createInventory(int rooms) throws Exception {
		UUID houseId = createHouse(this::exchange);
		UUID typeId = createRoomType(this::exchange, houseId, "Standard");
		return createNight(this::exchange, houseId, typeId, STAY_DATE, rooms);
	}

	private void assertOneRoomBooked(List<Reply> replies, Night night) throws Exception {
		Map<UUID, Integer> bookings = successfulBookings(replies, night);
		assertEquals(1, bookings.size());
		assertEquals(1, assertDatabase(jdbc, night, bookings, 0));
		assertAvailability(this::exchange, night, 0);
	}

	private Reply exchange(String method, String path, String body) throws Exception {
		var request = request(HttpMethod.valueOf(method), path);
		if (!body.isEmpty()) {
			request.contentType(MediaType.APPLICATION_JSON).content(body);
		}
		var response = mvc.perform(request).andReturn().getResponse();
		return new Reply(response.getStatus(), response.getContentAsString());
	}
}
