package com.tdb.guesthouse.tdb_backend.roombooking;

import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createHouse;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createNight;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createRoomType;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.mockMvcExchange;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.sendTogether;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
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
@Timeout(120)
class ReceiptConcurrencyTests {

	private static final int BOOKING_COUNT = 50;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Clock clock;

	@Test
	void fiftyConcurrentBookingsAcrossTwoInventoriesReceiveContiguousUniqueReceipts() throws Exception {
		Exchange exchange = mockMvcExchange(mvc);
		var guestHouseId = createHouse(exchange);
		var roomTypeId = createRoomType(exchange, guestHouseId, "Standard");
		LocalDate stayDate = LocalDate.now(clock).plusDays(10);
		LocalDate businessDate = LocalDate.now(clock);
		int financialYearStart = businessDate.getMonthValue() >= 4 ? businessDate.getYear() : businessDate.getYear() - 1;
		Night firstInventory = createNight(exchange, guestHouseId, roomTypeId, stayDate, BOOKING_COUNT / 2);
		Night secondInventory = createNight(exchange, guestHouseId, roomTypeId, stayDate.plusDays(1), BOOKING_COUNT / 2);

		List<Callable<Reply>> requests = new ArrayList<>();
		for (int index = 0; index < BOOKING_COUNT; index++) {
			Night target = index % 2 == 0 ? firstInventory : secondInventory;
			requests.add(() -> ConcurrentBookingRequests.book(exchange, target, 1));
		}
		List<Reply> replies = sendTogether(requests);

		assertEquals(BOOKING_COUNT, replies.size());
		assertTrue(replies.stream().allMatch(reply -> reply.status() == 201));
		Set<String> receipts = new TreeSet<>();
		for (Reply reply : replies) {
			assertTrue(reply.body().path("receiptNumber").isTextual());
			receipts.add(reply.body().path("receiptNumber").asText());
		}
		assertEquals(BOOKING_COUNT, receipts.size());
		assertEquals(IntStream.rangeClosed(1, BOOKING_COUNT).boxed().toList(),
				receipts.stream().map(receipt -> Integer.parseInt(receipt.substring(receipt.lastIndexOf('/') + 1)))
						.sorted().toList());
		assertEquals(1, jdbc.queryForObject("""
				SELECT COUNT(*) FROM receipt_counters
				WHERE guest_house_id = ? AND financial_year_start = ?
				""", Integer.class, guestHouseId, financialYearStart));
		assertEquals(BOOKING_COUNT, jdbc.queryForObject("""
				SELECT last_sequence FROM receipt_counters
				WHERE guest_house_id = ? AND financial_year_start = ?
				""", Integer.class, guestHouseId, financialYearStart));
		assertEquals(BOOKING_COUNT, jdbc.queryForObject("""
				SELECT COUNT(*) FROM room_bookings b
				JOIN nightly_room_inventory n ON n.id = b.nightly_inventory_id
				JOIN room_types r ON r.id = n.room_type_id
				WHERE r.guest_house_id = ?
				""", Integer.class, guestHouseId));
	}
}
