package com.tdb.guesthouse.tdb_backend.roombooking.model;

import java.util.Locale;
import java.util.UUID;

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
@Table(name = "room_types", uniqueConstraints = {
		@UniqueConstraint(name = "uk_room_type_guest_house_normalized_name", columnNames = { "guest_house_id",
				"normalized_name" }) })
public class RoomType {

	@Id
	@GeneratedValue
	@UuidGenerator
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "guest_house_id", nullable = false)
	private GuestHouse guestHouse;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(name = "normalized_name", nullable = false, length = 100)
	private String normalizedName;

	protected RoomType() {
	}

	public RoomType(GuestHouse guestHouse, String name) {
		this.guestHouse = guestHouse;
		this.name = name.trim();
		this.normalizedName = this.name.toLowerCase(Locale.ROOT);
	}

	public UUID getId() {
		return id;
	}

	public GuestHouse getGuestHouse() {
		return guestHouse;
	}

	public String getName() {
		return name;
	}

	public String getNormalizedName() {
		return normalizedName;
	}
}
