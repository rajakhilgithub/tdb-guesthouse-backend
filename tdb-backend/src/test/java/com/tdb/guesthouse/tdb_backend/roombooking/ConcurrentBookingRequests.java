package com.tdb.guesthouse.tdb_backend.roombooking;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

final class ConcurrentBookingRequests {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String HOUSES = "/api/v1/guest-houses";

	private ConcurrentBookingRequests() {
	}

	static UUID createHouse(Exchange exchange) throws Exception {
		return create(exchange, HOUSES, Map.of("name", "Concurrent Booking House"));
	}

	static UUID createRoomType(Exchange exchange, UUID houseId, String name) throws Exception {
		return create(exchange, HOUSES + "/" + houseId + "/room-types", Map.of("name", name));
	}

	static Night createNight(Exchange exchange, UUID houseId, UUID typeId, LocalDate date, int total) throws Exception {
		String nights = HOUSES + "/" + houseId + "/room-types/" + typeId + "/nights";
		UUID inventoryId = create(exchange, nights,
				Map.of("stayDate", date.toString(), "checkInTime", "14:00", "totalRooms", total));
		return new Night(inventoryId, typeId, date, total, HOUSES + "/" + houseId + "/bookings", nights + "/" + date);
	}

	private static UUID create(Exchange exchange, String path, Map<String, ?> payload) throws Exception {
		Reply reply = exchange.send("POST", path, JSON.writeValueAsString(payload));
		assertEquals(201, reply.status(), path);
		return UUID.fromString(reply.body().path("id").asText());
	}

	static Reply book(Exchange exchange, Night night, int quantity) throws Exception {
		Reply reply = exchange.send("POST", night.bookingPath(), JSON.writeValueAsString(Map.of(
				"roomTypeId", night.typeId(), "stayDate", night.date().toString(), "roomCount", quantity,
				"devoteeName", "Test Devotee", "devoteePhone", "0123456789")));
		if (reply.status() == 201) {
			assertEquals(quantity, reply.body().path("roomCount").asInt());
		}
		return reply;
	}

	static List<Reply> sendTogether(List<Callable<Reply>> requests) throws Exception {
		return sendTogether(requests, Executors.newFixedThreadPool(requests.size()));
	}

	static List<Reply> sendTogether(List<Callable<Reply>> requests, ExecutorService executor) throws Exception {
		CountDownLatch ready = new CountDownLatch(requests.size());
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Reply>> futures = new ArrayList<>();
		try (AutoCloseable shutdown = () -> {
			futures.forEach(future -> future.cancel(true));
			executor.shutdownNow();
			assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "Booking executor did not terminate");
		}) {
			for (Callable<Reply> request : requests) {
				futures.add(executor.submit(() -> {
					ready.countDown();
					assertTrue(start.await(10, TimeUnit.SECONDS), "The start latch was not released");
					return request.call();
				}));
			}
			assertTrue(ready.await(10, TimeUnit.SECONDS), "All request workers must be ready");
			start.countDown();
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
			List<Reply> replies = new ArrayList<>();
			List<AssertionError> failures = new ArrayList<>();
			for (int index = 0; index < futures.size(); index++) {
				try {
					replies.add(futures.get(index).get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS));
				} catch (ExecutionException exception) {
					failures.add(new AssertionError("Request worker " + index + " failed", exception.getCause()));
				} catch (TimeoutException exception) {
					failures.add(new AssertionError("Request worker " + index + " timed out", exception));
				}
			}
			assertAll("Concurrent booking requests", failures.stream().map(failure -> () -> { throw failure; }));
			return replies;
		}
	}

	static Map<UUID, Integer> successfulBookings(List<Reply> replies, Night night) {
		Map<UUID, Integer> bookings = new HashMap<>();
		for (Reply reply : replies) {
			JsonNode body = reply.body();
			if (reply.status() == 201) {
				Integer previous = bookings.put(UUID.fromString(body.path("bookingId").asText()),
						body.path("roomCount").asInt());
				assertNull(previous, "Each successful response must identify a distinct booking");
			} else {
				assertEquals(409, reply.status(), () -> "Unexpected booking status with code " + body.path("code"));
				assertEquals(409, body.path("status").asInt());
				assertEquals("INSUFFICIENT_CAPACITY", body.path("code").asText());
				assertEquals(night.bookingPath(), body.path("path").asText());
				assertTrue(body.path("timestamp").isTextual());
				assertTrue(body.path("message").isTextual());
				assertTrue(body.path("fieldErrors").isArray() && body.path("fieldErrors").isEmpty());
			}
		}
		return bookings;
	}

	static void assertAvailability(Exchange exchange, Night night, int remaining) throws Exception {
		Reply reply = exchange.send("GET", night.availabilityPath(), "");
		assertEquals(200, reply.status());
		assertEquals(night.inventoryId().toString(), reply.body().path("id").asText());
		assertEquals(night.total(), reply.body().path("totalRooms").asInt(-1));
		assertEquals(remaining, reply.body().path("remainingRooms").asInt(-1));
	}

	static int assertDatabase(JdbcTemplate jdbc, Night night, Map<UUID, Integer> bookings, int remaining) {
		int actualRemaining = jdbc.queryForObject("select available_rooms from nightly_room_inventory where id = ?",
				Integer.class, night.inventoryId());
		Map<UUID, Integer> storedBookings = jdbc.query("select id, room_count from room_bookings where nightly_inventory_id = ?",
				(row, index) -> Map.entry(row.getObject("id", UUID.class), row.getInt("room_count")), night.inventoryId())
				.stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
		int bookedRooms = storedBookings.values().stream().mapToInt(Integer::intValue).sum();
		assertEquals(bookings, storedBookings);
		assertEquals(remaining, actualRemaining);
		assertEquals(night.total(), actualRemaining + bookedRooms);
		return bookedRooms;
	}

	static void assertTenRoomBurst(String mode, List<Reply> replies, JdbcTemplate jdbc, Night night,
			Exchange... readers) throws Exception {
		Map<UUID, Integer> bookings = successfulBookings(replies, night);
		long capacityConflicts = replies.stream().filter(reply -> reply.status() == 409).count();
		long serverErrors = replies.stream().filter(reply -> reply.status() >= 500).count();
		assertEquals(10, bookings.size());
		assertEquals(40, capacityConflicts);
		assertEquals(0, serverErrors);
		int bookedRooms = assertDatabase(jdbc, night, bookings, 0);
		assertEquals(10, bookedRooms);
		for (Exchange reader : readers) {
			assertAvailability(reader, night, 0);
		}
		System.out.printf("%s booking burst -- %d created, %d capacity conflicts, %d server errors, "
				+ "%d remaining, %d booked rooms%n", mode, bookings.size(), capacityConflicts, serverErrors,
				night.total() - bookedRooms, bookedRooms);
	}

	record Night(UUID inventoryId, UUID typeId, LocalDate date, int total, String bookingPath, String availabilityPath) {
	}

	record Reply(int status, JsonNode body) {
		Reply(int status, String body) throws Exception {
			this(status, JSON.readTree(body));
		}
	}

	@FunctionalInterface
	interface Exchange {
		Reply send(String method, String path, String body) throws Exception;
	}
}
