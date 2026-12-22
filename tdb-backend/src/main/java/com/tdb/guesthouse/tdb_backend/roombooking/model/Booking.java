package com.tdb.guesthouse.tdb_backend.roombooking.model;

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

@Entity
@Table(name = "room_bookings")
@Check(constraints = "room_count > 0")
public class Booking {

	@Id
	@GeneratedValue
	@UuidGenerator
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "nightly_inventory_id", nullable = false)
	private NightlyRoomInventory nightlyInventory;

	@Column(name = "room_count", nullable = false)
	private int roomCount;

	@Column(name = "devotee_name", nullable = false, length = 100)
	private String devoteeName;

	@Column(name = "devotee_phone", nullable = false, length = 32)
	private String devoteePhone;

	protected Booking() {
	}

	public Booking(NightlyRoomInventory nightlyInventory, int roomCount, String devoteeName, String devoteePhone) {
		this.nightlyInventory = nightlyInventory;
		this.roomCount = roomCount;
		this.devoteeName = devoteeName.trim();
		this.devoteePhone = devoteePhone.trim();
	}

	public UUID getId() {
		return id;
	}

	public NightlyRoomInventory getNightlyInventory() {
		return nightlyInventory;
	}

	public int getRoomCount() {
		return roomCount;
	}

	public String getDevoteeName() {
		return devoteeName;
	}

	public String getDevoteePhone() {
		return devoteePhone;
	}
}
