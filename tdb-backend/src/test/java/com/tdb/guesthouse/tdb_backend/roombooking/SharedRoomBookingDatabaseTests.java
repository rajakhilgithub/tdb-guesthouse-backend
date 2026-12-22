package com.tdb.guesthouse.tdb_backend.roombooking;

import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertAvailability;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertCancellationBurst;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertSameKeyBurst;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.assertTenRoomBurst;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.book;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.cancel;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createHouse;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createNight;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.createRoomType;
import static com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.sendTogether;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.h2.tools.Server;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import com.tdb.guesthouse.tdb_backend.TdbBackendApplication;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Exchange;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Night;
import com.tdb.guesthouse.tdb_backend.roombooking.ConcurrentBookingRequests.Reply;

class SharedRoomBookingDatabaseTests {

	@Test
	@Timeout(150)
	void twoJvmInstancesShareTenRooms() throws Exception {
		String database = "mem:shared_bookings_" + UUID.randomUUID();
		try (Connection anchor = DriverManager.getConnection("jdbc:h2:" + database, "sa", "")) {
			Server server = Server.createTcpServer("-tcpPort", "0", "-tcpDaemon").start();
			try {
				String jdbcUrl = "jdbc:h2:tcp://127.0.0.1:" + server.getPort() + "/" + database;
				try (ApplicationProcess first = ApplicationProcess.start(jdbcUrl, "create");
						ApplicationProcess second = ApplicationProcess.start(jdbcUrl, "validate");
						HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
					assertNotEquals(first.process().pid(), second.process().pid());
					assertNotEquals(first.baseUri(), second.baseUri());
					Exchange firstApi = http(client, first.baseUri());
					Exchange secondApi = http(client, second.baseUri());
					UUID houseId = createHouse(firstApi);
					UUID typeId = createRoomType(firstApi, houseId, "Standard");
					Night night = createNight(firstApi, houseId, typeId, LocalDate.of(2027, 5, 2), 10);
					assertAvailability(firstApi, night, 10);
					assertAvailability(secondApi, night, 10);

					List<Callable<Reply>> requests = new ArrayList<>();
					for (int index = 0; index < 25; index++) {
						requests.add(() -> book(firstApi, night, 1));
						requests.add(() -> book(secondApi, night, 1));
					}
					List<Reply> replies = sendTogether(requests);
					JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(anchor, true));
					assertTenRoomBurst("Two JVMs", replies, jdbc, night, firstApi, secondApi);

					Night retryNight = createNight(firstApi, houseId, typeId, night.date().plusDays(1), 10);
					String key = UUID.randomUUID().toString();
					List<Callable<Reply>> retries = new ArrayList<>();
					for (int index = 0; index < 25; index++) {
						retries.add(() -> book(firstApi, retryNight, 1, key));
						retries.add(() -> book(secondApi, retryNight, 1, key));
					}
					assertSameKeyBurst("Two JVMs", sendTogether(retries), jdbc, retryNight, key, 50, firstApi, secondApi);

					Night cancelNight = createNight(firstApi, houseId, typeId, CancellationTestClock.STAY_DATE.plusDays(2), 10);
					Reply created = book(firstApi, cancelNight, 2);
					assertEquals(201, created.status());
					UUID bookingId = UUID.fromString(created.body().path("bookingId").asText());
					assertAvailability(secondApi, cancelNight, 8);
					List<Callable<Reply>> cancellations = new ArrayList<>();
					for (int index = 0; index < 25; index++) {
						cancellations.add(() -> cancel(firstApi, bookingId));
						cancellations.add(() -> cancel(secondApi, bookingId));
					}
					assertCancellationBurst("Two JVMs", sendTogether(cancellations), jdbc, cancelNight, bookingId, 50,
							firstApi, secondApi);
				}
			} finally {
				server.stop();
			}
		}
	}

	private static Exchange http(HttpClient client, URI baseUri) {
		return (method, path, body, key) -> {
			HttpRequest.Builder request = HttpRequest.newBuilder(baseUri.resolve(path)).timeout(Duration.ofSeconds(30));
			if (body.isEmpty()) {
				request.method(method, HttpRequest.BodyPublishers.noBody());
			} else {
				request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
			}
			if (key != null) {
				request.header("Idempotency-Key", key);
			}
			HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
			return new Reply(response.statusCode(), response.body());
		};
	}

	public static class TestApplication {

		private static final String READY_PORT = "BOOKING_TEST_READY_PORT=";

		public static void main(String[] args) {
			var context = (WebServerApplicationContext) SpringApplication.run(
					new Class<?>[] { TdbBackendApplication.class, CancellationTestClock.Config.class }, args);
			System.out.println(READY_PORT + context.getWebServer().getPort());
		}
	}

	private record ApplicationProcess(Process process, Thread outputReader, URI baseUri) implements AutoCloseable {

		static ApplicationProcess start(String jdbcUrl, String ddlMode) throws Exception {
			String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
			String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
			Process process = new ProcessBuilder(java, "-cp", classpath, TestApplication.class.getName(),
					"--server.address=127.0.0.1", "--server.port=0", "--spring.datasource.url=" + jdbcUrl,
					"--spring.jpa.hibernate.ddl-auto=" + ddlMode).redirectErrorStream(true).start();
			CompletableFuture<Integer> port = new CompletableFuture<>();
			StringBuffer startupLog = new StringBuffer();
			Thread outputReader = Thread.startVirtualThread(() -> readOutput(process, port, startupLog));
			try {
				return new ApplicationProcess(process, outputReader,
						URI.create("http://127.0.0.1:" + port.get(30, TimeUnit.SECONDS)));
			} catch (Exception exception) {
				stop(process, outputReader);
				throw new AssertionError("Booking application failed to start with ddl-auto=" + ddlMode
						+ System.lineSeparator() + startupLog, exception);
			}
		}

		private static void readOutput(Process process, CompletableFuture<Integer> port, StringBuffer startupLog) {
			try (var output = process.inputReader()) {
				String line;
				while ((line = output.readLine()) != null) {
					if (line.startsWith(TestApplication.READY_PORT)) {
						port.complete(Integer.parseInt(line.substring(TestApplication.READY_PORT.length())));
					} else if (!port.isDone()) {
						startupLog.append(line).append(System.lineSeparator());
					}
				}
				port.completeExceptionally(new IllegalStateException("Application exited before reporting its HTTP port"));
			} catch (IOException | RuntimeException exception) {
				port.completeExceptionally(exception);
			}
		}

		@Override
		public void close() throws InterruptedException {
			stop(process, outputReader);
		}

		private static void stop(Process process, Thread outputReader) throws InterruptedException {
			try {
				process.destroy();
				if (!process.waitFor(5, TimeUnit.SECONDS)) {
					process.destroyForcibly();
					assertTrue(process.waitFor(5, TimeUnit.SECONDS), "Application process did not terminate");
				}
				assertTrue(outputReader.join(Duration.ofSeconds(5)), "Application output reader did not terminate");
			} finally {
				if (process.isAlive()) {
					process.destroyForcibly();
				}
			}
		}
	}
}
