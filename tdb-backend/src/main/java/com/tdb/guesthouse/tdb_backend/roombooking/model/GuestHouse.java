package com.tdb.guesthouse.tdb_backend.roombooking.model;

import java.util.UUID;

import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "guest_houses")
public class GuestHouse {

	@Id
	@GeneratedValue
	@UuidGenerator
	private UUID id;

	@Column(nullable = false, length = 100)
	private String name;

	protected GuestHouse() {
	}

	public GuestHouse(String name) {
		this.name = name.trim();
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}
}
