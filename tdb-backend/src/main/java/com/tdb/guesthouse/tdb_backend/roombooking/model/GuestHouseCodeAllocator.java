package com.tdb.guesthouse.tdb_backend.roombooking.model;

import org.hibernate.annotations.Check;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "guest_house_code_allocator")
@Check(name = "ck_guest_house_code_sequence", constraints = "id = 1 and last_sequence between 0 and 99999999")
public class GuestHouseCodeAllocator {

	@Id
	@Column(name = "id", nullable = false)
	private int id;

	@Column(name = "last_sequence", nullable = false)
	private long lastSequence;

	protected GuestHouseCodeAllocator() {
	}

	public long getLastSequence() {
		return lastSequence;
	}

	public void allocateNext() {
		lastSequence++;
	}
}
