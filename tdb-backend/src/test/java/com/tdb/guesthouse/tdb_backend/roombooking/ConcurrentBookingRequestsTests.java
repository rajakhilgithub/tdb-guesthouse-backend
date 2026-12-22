package com.tdb.guesthouse.tdb_backend.roombooking;

import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.sendTogether;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.MultipleFailuresError;

import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Reply;

class ConcurrentBookingRequestsTests {

	private static final String SHUTDOWN_FAILURE = "Booking executor did not terminate";

	@Test
	void preservesWorkerFailuresWhenShutdownTimesOut() throws Exception {
		var firstFailure = new IllegalStateException("First request failed");
		var secondFailure = new IllegalArgumentException("Second request failed");
		try (var workers = Executors.newFixedThreadPool(2)) {
			ExecutorService executor = withShutdownTimeout(workers);
			MultipleFailuresError failure = assertThrows(MultipleFailuresError.class, () -> sendTogether(List.of(
					() -> { throw firstFailure; }, () -> { throw secondFailure; }), executor));

			assertEquals(List.of(firstFailure, secondFailure),
					failure.getFailures().stream().map(Throwable::getCause).toList());
			assertTrue(Arrays.stream(failure.getSuppressed())
					.anyMatch(error -> error instanceof AssertionFailedError && error.getMessage().contains(SHUTDOWN_FAILURE)));
		}
	}

	@Test
	void reportsShutdownTimeoutWhenWorkersSucceed() throws Exception {
		try (var workers = Executors.newSingleThreadExecutor()) {
			ExecutorService executor = withShutdownTimeout(workers);
			AssertionFailedError failure = assertThrows(AssertionFailedError.class,
					() -> sendTogether(List.of(() -> new Reply(201, "{}")), executor));

			assertTrue(failure.getMessage().contains(SHUTDOWN_FAILURE));
			assertEquals(0, failure.getSuppressed().length);
		}
	}

	private ExecutorService withShutdownTimeout(ExecutorService workers) throws InterruptedException {
		ExecutorService executor = mock(ExecutorService.class, delegatesTo(workers));
		doReturn(false).when(executor).awaitTermination(10, TimeUnit.SECONDS);
		return executor;
	}
}
