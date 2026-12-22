package com.tdb.guesthouse.tdb_backend.roombooking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseRequest;
import com.tdb.guesthouse.tdb_backend.roombooking.api.GuestHouseResponse;
import com.tdb.guesthouse.tdb_backend.roombooking.service.GuestHouseService;

@SpringBootTest
class GuestHouseCodeConcurrencyTests {

	private static final int HOUSE_COUNT = 8;

	@Autowired
	private GuestHouseService guestHouseService;

	@Test
	void concurrentlyCreatedGuestHousesReceiveDistinctStableCodes() throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(HOUSE_COUNT);
		CountDownLatch ready = new CountDownLatch(HOUSE_COUNT);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<GuestHouseResponse>> requests = new ArrayList<>();
		try {
			for (int index = 0; index < HOUSE_COUNT; index++) {
				int houseNumber = index;
				requests.add(executor.submit(() -> {
					ready.countDown();
					assertTrue(start.await(5, TimeUnit.SECONDS));
					return guestHouseService.create(new GuestHouseRequest("Concurrent House " + houseNumber));
				}));
			}
			assertTrue(ready.await(5, TimeUnit.SECONDS));
			start.countDown();

			List<GuestHouseResponse> responses = new ArrayList<>();
			for (Future<GuestHouseResponse> request : requests) {
				responses.add(request.get(10, TimeUnit.SECONDS));
			}

			assertEquals(HOUSE_COUNT, new HashSet<>(responses.stream().map(GuestHouseResponse::code).toList()).size());
			assertTrue(responses.stream().allMatch(response -> response.code().matches("GH[0-9]{8}")));
		} finally {
			executor.shutdownNow();
			assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
		}
	}
}
