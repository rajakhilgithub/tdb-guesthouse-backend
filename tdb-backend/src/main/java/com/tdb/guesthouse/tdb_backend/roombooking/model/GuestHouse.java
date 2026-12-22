package com.tdb.guesthouse.tdb_backend.roombooking.model;

import java.util.UUID;

import org.hibernate.annotations.Check;
import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "guest_houses", uniqueConstraints = {
		@UniqueConstraint(name = "uk_guest_house_code", columnNames = "code") })
@Check(name = "ck_guest_house_code_format", constraints = "code REGEXP '^[A-Z0-9]{2,10}$'")
public class GuestHouse {

	@Id
	@GeneratedValue
	@UuidGenerator
	private UUID id;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(nullable = false, length = 10, updatable = false)
	private String code;

	protected GuestHouse() {
	}

	public GuestHouse(String name, String code) {
		this.name = name.trim();
		this.code = code;
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getCode() {
		return code;
	}
}
