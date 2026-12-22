package com.tdb.guesthouse.tdb_backend.roombooking.model;

import org.hibernate.annotations.Check;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

@Entity
@Table(name = "receipt_counters")
@Check(name = "ck_receipt_counter_range", constraints = "financial_year_start >= 1 and last_sequence between 0 and 999999")
public class ReceiptCounter {

	@EmbeddedId
	private ReceiptCounterId id;

	@MapsId("guestHouseId")
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "guest_house_id", nullable = false,
			foreignKey = @ForeignKey(name = "fk_receipt_counters_guest_house"))
	private GuestHouse guestHouse;

	@Column(name = "last_sequence", nullable = false)
	private int lastSequence;

	protected ReceiptCounter() {
	}

	public ReceiptCounter(GuestHouse guestHouse, int financialYearStart, int lastSequence) {
		this.id = new ReceiptCounterId(guestHouse.getId(), financialYearStart);
		this.guestHouse = guestHouse;
		this.lastSequence = lastSequence;
	}

	public GuestHouse getGuestHouse() {
		return guestHouse;
	}

	public int getFinancialYearStart() {
		return id.getFinancialYearStart();
	}

	public int getLastSequence() {
		return lastSequence;
	}

	public void increment() {
		if (lastSequence >= 999_999) {
			throw new IllegalStateException("Receipt counter is exhausted");
		}
		lastSequence++;
	}
}
