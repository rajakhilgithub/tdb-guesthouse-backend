package com.tdb.guesthouse.tdb_backend.roombooking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.persistence.PersistenceException;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.tdb.guesthouse.tdb_backend.roombooking.model.Booking;
import com.tdb.guesthouse.tdb_backend.roombooking.model.BookingStatus;
import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.NightlyRoomInventory;
import com.tdb.guesthouse.tdb_backend.roombooking.model.RoomType;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.NightlyRoomInventoryRepository;

@DataJpaTest
class RoomBookingEntityMappingTests {

	private static final AtomicInteger GUEST_HOUSE_CODES = new AtomicInteger();

	@Autowired
	private TestEntityManager entityManager;

	@Autowired
	private NightlyRoomInventoryRepository inventoryRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void persistsAndLoadsBookingThroughGuestHouseAndInventoryRelations() {
		GuestHouse guestHouse = entityManager.persist(newGuestHouse("Temple Guest House"));
		RoomType roomType = entityManager.persist(new RoomType(guestHouse, "Standard"));
		NightlyRoomInventory inventory = entityManager.persist(
				new NightlyRoomInventory(roomType, LocalDate.of(2027, 1, 15), LocalTime.of(14, 0), 8));
		Booking booking = entityManager.persist(new Booking(inventory, 2, "Test Devotee", "0123456789",
				Instant.parse("2027-01-01T00:00:00Z"), "GH00000001/2026-27/000001"));

		entityManager.flush();
		entityManager.clear();

		NightlyRoomInventory loadedInventory = entityManager.find(NightlyRoomInventory.class,
				booking.getNightlyInventory().getId());
		assertEquals(8, loadedInventory.getAvailableRooms());

		Booking loaded = entityManager.find(Booking.class, booking.getId());
		assertNotNull(loaded);
		assertEquals(2, loaded.getRoomCount());
		assertEquals(BookingStatus.CONFIRMED, loaded.getStatus());
		assertNull(loaded.getCancelledAt());
		assertEquals(LocalDate.of(2027, 1, 15), loaded.getNightlyInventory().getStayDate());
		assertEquals("Standard", loaded.getNightlyInventory().getRoomType().getName());
		assertEquals("Temple Guest House",
				loaded.getNightlyInventory().getRoomType().getGuestHouse().getName());
		assertEquals("GH00000001/2026-27/000001", loaded.getReceiptNumber());
		assertEquals(Instant.parse("2027-01-01T00:00:00Z"), loaded.getCreatedAt());
	}

	@Test
	void allowsSameRoomTypeNameUnderDifferentGuestHouses() {
		GuestHouse first = entityManager.persist(newGuestHouse("First House"));
		GuestHouse second = entityManager.persist(newGuestHouse("Second House"));

		entityManager.persist(new RoomType(first, "Standard"));
		entityManager.persist(new RoomType(second, "Standard"));

		entityManager.flush();
	}

	@Test
	void rejectsCaseInsensitiveDuplicateRoomTypeNameWithinGuestHouse() {
		GuestHouse guestHouse = entityManager.persist(newGuestHouse("Guest House"));
		entityManager.persist(new RoomType(guestHouse, "Standard"));
		entityManager.persist(new RoomType(guestHouse, "standard"));

		assertThrows(PersistenceException.class, entityManager::flush);
	}

	@Test
	void rejectsDuplicateInventoryForRoomTypeAndDate() {
		GuestHouse guestHouse = entityManager.persist(newGuestHouse("Guest House"));
		RoomType roomType = entityManager.persist(new RoomType(guestHouse, "Standard"));
		LocalDate stayDate = LocalDate.of(2027, 1, 15);
		entityManager.persist(new NightlyRoomInventory(roomType, stayDate, LocalTime.of(14, 0), 8));
		entityManager.persist(new NightlyRoomInventory(roomType, stayDate, LocalTime.of(15, 0), 10));

		assertThrows(PersistenceException.class, entityManager::flush);
	}

	@Test
	void rejectsNonPositiveInventoryCapacity() {
		GuestHouse guestHouse = entityManager.persist(newGuestHouse("Guest House"));
		RoomType roomType = entityManager.persist(new RoomType(guestHouse, "Standard"));
		entityManager.persist(
				new NightlyRoomInventory(roomType, LocalDate.of(2027, 1, 15), LocalTime.of(14, 0), 0));

		assertThrows(PersistenceException.class, entityManager::flush);
	}

	@Test
	void rejectsAvailableRoomCountOutsideCapacityRange() {
		GuestHouse guestHouse = entityManager.persist(newGuestHouse("Guest House"));
		RoomType roomType = entityManager.persist(new RoomType(guestHouse, "Standard"));
		NightlyRoomInventory inventory = entityManager.persist(
				new NightlyRoomInventory(roomType, LocalDate.of(2027, 1, 15), LocalTime.of(14, 0), 8));
		entityManager.flush();

		assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
				"update nightly_room_inventory set available_rooms = ? where id = ?",
				9, inventory.getId()));
		assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
				"update nightly_room_inventory set available_rooms = ? where id = ?",
				-1, inventory.getId()));
	}

	@Test
	void rejectsNonPositiveBookingRoomCount() {
		GuestHouse guestHouse = entityManager.persist(newGuestHouse("Guest House"));
		RoomType roomType = entityManager.persist(new RoomType(guestHouse, "Standard"));
		NightlyRoomInventory inventory = entityManager.persist(
				new NightlyRoomInventory(roomType, LocalDate.of(2027, 1, 15), LocalTime.of(14, 0), 8));
		entityManager.persist(new Booking(inventory, 0, "Test Devotee", "0123456789",
				Instant.parse("2027-01-01T00:00:00Z"), "GH00000001/2026-27/000001"));

		assertThrows(PersistenceException.class, entityManager::flush);
	}

	@Test
	void receiptNumberIsGloballyUnique() {
		GuestHouse guestHouse = entityManager.persist(newGuestHouse("Receipt House"));
		RoomType roomType = entityManager.persist(new RoomType(guestHouse, "Standard"));
		NightlyRoomInventory inventory = entityManager.persist(
				new NightlyRoomInventory(roomType, LocalDate.of(2027, 1, 15), LocalTime.of(14, 0), 8));
		String receipt = "GH00000001/2026-27/000001";
		entityManager.persist(new Booking(inventory, 1, "First Devotee", "0123456789",
				Instant.parse("2027-01-01T00:00:00Z"), receipt));
		entityManager.persist(new Booking(inventory, 1, "Second Devotee", "0123456788",
				Instant.parse("2027-01-01T00:00:01Z"), receipt));

		assertThrows(PersistenceException.class, entityManager::flush);
	}

	@Test
	void receiptCounterRejectsSequencesOutsideTheConfiguredRange() {
		GuestHouse guestHouse = entityManager.persistAndFlush(newGuestHouse("Counter House"));

		assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
				INSERT INTO receipt_counters (guest_house_id, financial_year_start, last_sequence)
				VALUES (?, 2027, -1)
				""", guestHouse.getId()));
		assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
				INSERT INTO receipt_counters (guest_house_id, financial_year_start, last_sequence)
				VALUES (?, 2027, 1000000)
				""", guestHouse.getId()));
	}

	@Test
	void receiptCounterEnforcesGuestHouseForeignKeyAndCompositeUniqueness() {
		GuestHouse guestHouse = entityManager.persistAndFlush(newGuestHouse("Counter Constraint House"));
		jdbcTemplate.update("""
				INSERT INTO receipt_counters (guest_house_id, financial_year_start, last_sequence)
				VALUES (?, 2027, 1)
				""", guestHouse.getId());

		assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
				INSERT INTO receipt_counters (guest_house_id, financial_year_start, last_sequence)
				VALUES (?, 2027, 2)
				""", guestHouse.getId()));
		assertThrows(DataAccessException.class, () -> jdbcTemplate.update("""
				INSERT INTO receipt_counters (guest_house_id, financial_year_start, last_sequence)
				VALUES (?, 2028, 1)
				""", UUID.randomUUID()));
	}

	@Test
	void reservesOnlyAvailableRoomsAndReloadsUpdatedInventory() {
		GuestHouse guestHouse = entityManager.persist(newGuestHouse("Reservation House"));
		RoomType roomType = entityManager.persist(new RoomType(guestHouse, "Standard"));
		LocalDate stayDate = LocalDate.of(2027, 1, 15);
		NightlyRoomInventory inventory = entityManager.persist(
				new NightlyRoomInventory(roomType, stayDate, LocalTime.of(14, 0), 2));
		UUID inventoryId = inventoryRepository.findScopedId(roomType.getId(), guestHouse.getId(), stayDate)
				.orElseThrow();
		assertEquals(inventory.getId(), inventoryId);
		assertEquals(0, inventoryRepository.reserveRooms(inventoryId, 3));
		assertEquals(2, inventoryRepository.findById(inventoryId).orElseThrow().getAvailableRooms());

		assertEquals(1, inventoryRepository.reserveRooms(inventoryId, 2));
		assertEquals(0, inventoryRepository.findForBookingById(inventoryId).orElseThrow().getAvailableRooms());
	}

	@Test
	void bookingStateAndCancellationTimestampMustAgree() {
		GuestHouse house = entityManager.persist(newGuestHouse("State House"));
		RoomType type = entityManager.persist(new RoomType(house, "Standard"));
		NightlyRoomInventory inventory = entityManager.persist(
				new NightlyRoomInventory(type, LocalDate.of(2027, 1, 15), LocalTime.of(14, 0), 2));
		Booking booking = entityManager.persistAndFlush(new Booking(inventory, 2, "Test Devotee", "0123456789",
				Instant.parse("2027-01-01T00:00:00Z"), "GH00000001/2026-27/000001"));

		assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
				"update room_bookings set status = 'CANCELLED' where id = ?", booking.getId()));
		assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
				"update room_bookings set cancelled_at = current_timestamp where id = ?", booking.getId()));
		assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
				"update room_bookings set status = 'UNKNOWN' where id = ?", booking.getId()));
	}

	@Test
	void restoresOnlyTheTargetInventoryAndOnlyWithinCapacity() {
		GuestHouse house = entityManager.persist(newGuestHouse("Restoration House"));
		RoomType type = entityManager.persist(new RoomType(house, "Standard"));
		LocalDate stayDate = LocalDate.of(2027, 1, 15);
		UUID target = entityManager.persist(new NightlyRoomInventory(type, stayDate, LocalTime.of(14, 0), 4)).getId();
		UUID other = entityManager.persist(new NightlyRoomInventory(type, stayDate.plusDays(1), LocalTime.of(14, 0), 4))
				.getId();
		assertEquals(1, inventoryRepository.reserveRooms(target, 2));
		assertEquals(1, inventoryRepository.reserveRooms(other, 3));

		assertEquals(0, inventoryRepository.restoreRooms(target, 3));
		assertEquals(2, inventoryRepository.findById(target).orElseThrow().getAvailableRooms());
		assertEquals(1, inventoryRepository.restoreRooms(target, 2));
		assertEquals(4, inventoryRepository.findById(target).orElseThrow().getAvailableRooms());
		assertEquals(1, inventoryRepository.findById(other).orElseThrow().getAvailableRooms());
	}

	@Test
	void inventoryLookupsAreScopedToRoomTypeAndStayDate() {
		GuestHouse firstHouse = entityManager.persist(newGuestHouse("First House"));
		GuestHouse secondHouse = entityManager.persist(newGuestHouse("Second House"));
		RoomType firstType = entityManager.persist(new RoomType(firstHouse, "Standard"));
		RoomType secondType = entityManager.persist(new RoomType(secondHouse, "Standard"));
		LocalDate stayDate = LocalDate.of(2027, 1, 15);
		NightlyRoomInventory firstNight = entityManager.persist(
				new NightlyRoomInventory(firstType, stayDate, LocalTime.of(14, 0), 8));
		NightlyRoomInventory secondNight = entityManager.persist(
				new NightlyRoomInventory(firstType, stayDate.plusDays(1), LocalTime.of(14, 0), 8));
		NightlyRoomInventory otherHouseNight = entityManager.persist(
				new NightlyRoomInventory(secondType, stayDate, LocalTime.of(14, 0), 8));
		entityManager.flush();
		entityManager.clear();

		assertEquals(8, inventoryRepository.findByRoomType_IdAndStayDate(firstType.getId(), stayDate)
				.orElseThrow().getAvailableRooms());
		assertEquals(8, inventoryRepository.findByRoomType_IdAndStayDate(firstType.getId(), stayDate.plusDays(1))
				.orElseThrow().getAvailableRooms());
		assertEquals(8, inventoryRepository.findByRoomType_IdAndStayDate(secondType.getId(), stayDate)
				.orElseThrow().getAvailableRooms());
		assertEquals(firstNight.getId(),
				inventoryRepository.findByRoomType_IdAndStayDate(firstType.getId(), stayDate).orElseThrow().getId());
		assertFalse(inventoryRepository.findByRoomType_IdAndRoomType_GuestHouse_IdAndStayDate(
				firstType.getId(), secondHouse.getId(), stayDate).isPresent());
	}

	private GuestHouse newGuestHouse(String name) {
		return new GuestHouse(name, "GH" + "%08d".formatted(GUEST_HOUSE_CODES.incrementAndGet()));
	}
}
