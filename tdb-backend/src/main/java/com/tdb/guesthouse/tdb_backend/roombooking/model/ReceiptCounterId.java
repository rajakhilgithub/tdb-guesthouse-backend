package com.tdb.guesthouse.tdb_backend.roombooking.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class ReceiptCounterId implements Serializable {

	@Column(name = "guest_house_id", nullable = false)
	private UUID guestHouseId;

	@Column(name = "financial_year_start", nullable = false)
	private int financialYearStart;

	protected ReceiptCounterId() {
	}

	public ReceiptCounterId(UUID guestHouseId, int financialYearStart) {
		this.guestHouseId = guestHouseId;
		this.financialYearStart = financialYearStart;
	}

	public UUID getGuestHouseId() {
		return guestHouseId;
	}

	public int getFinancialYearStart() {
		return financialYearStart;
	}

	@Override
	public boolean equals(Object other) {
		if (this == other) {
			return true;
		}
		if (!(other instanceof ReceiptCounterId that)) {
			return false;
		}
		return financialYearStart == that.financialYearStart && Objects.equals(guestHouseId, that.guestHouseId);
	}

	@Override
	public int hashCode() {
		return Objects.hash(guestHouseId, financialYearStart);
	}
}
