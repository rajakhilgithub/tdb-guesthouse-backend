package com.tdb.guesthouse.tdb_backend.roombooking.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import org.hibernate.annotations.Check;
import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "nightly_room_inventory", uniqueConstraints = {
		@UniqueConstraint(name = "uk_inventory_room_type_stay_date", columnNames = { "room_type_id", "stay_date" }) })
@Check(constraints = "total_rooms > 0 and available_rooms >= 0 and available_rooms <= total_rooms")
public class NightlyRoomInventory {

	@Id
	@GeneratedValue
	@UuidGenerator
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "room_type_id", nullable = false)
	private RoomType roomType;

	@Column(name = "stay_date", nullable = false)
	private LocalDate stayDate;

	@Column(name = "check_in_time", nullable = false)
	private LocalTime checkInTime;

	@Column(name = "total_rooms", nullable = false)
	private int totalRooms;

	@Column(name = "available_rooms", nullable = false)
	private int availableRooms;

	protected NightlyRoomInventory() {
	}

	public NightlyRoomInventory(RoomType roomType, LocalDate stayDate, LocalTime checkInTime, int totalRooms) {
		this.roomType = roomType;
		this.stayDate = stayDate;
		this.checkInTime = checkInTime;
		this.totalRooms = totalRooms;
		this.availableRooms = totalRooms;
	}

	public UUID getId() {
		return id;
	}

	public RoomType getRoomType() {
		return roomType;
	}

	public LocalDate getStayDate() {
		return stayDate;
	}

	public LocalTime getCheckInTime() {
		return checkInTime;
	}

	public int getTotalRooms() {
		return totalRooms;
	}

	public int getAvailableRooms() {
		return availableRooms;
	}

	public void decrementAvailableRooms(int roomCount) {
		this.availableRooms -= roomCount;
	}
}
