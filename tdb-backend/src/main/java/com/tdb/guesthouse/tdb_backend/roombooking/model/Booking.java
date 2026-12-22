package com.tdb.guesthouse.tdb_backend.roombooking.model;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.Check;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "room_bookings", uniqueConstraints = {
		@UniqueConstraint(name = "uk_booking_receipt_number", columnNames = "receipt_number") })
@Check(constraints = "room_count > 0")
@Check(name = "ck_booking_cancellation", constraints = """
		(status = 'CONFIRMED' and cancelled_at is null)
		or (status = 'CANCELLED' and cancelled_at is not null)
		""")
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

	@Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "timestamp(6) with time zone")
	private Instant createdAt;

	@Column(name = "receipt_number", nullable = false, updatable = false, length = 100)
	private String receiptNumber;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "status", nullable = false, length = 9)
	@ColumnDefault("'CONFIRMED'")
	private BookingStatus status = BookingStatus.CONFIRMED;

	@Column(name = "cancelled_at", columnDefinition = "timestamp(6) with time zone")
	private Instant cancelledAt;

	protected Booking() {
	}

	public Booking(NightlyRoomInventory nightlyInventory, int roomCount, String devoteeName, String devoteePhone,
			Instant createdAt, String receiptNumber) {
		this.nightlyInventory = nightlyInventory;
		this.roomCount = roomCount;
		this.devoteeName = devoteeName.trim();
		this.devoteePhone = devoteePhone.trim();
		this.createdAt = createdAt;
		this.receiptNumber = receiptNumber;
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

	public Instant getCreatedAt() {
		return createdAt;
	}

	public String getReceiptNumber() {
		return receiptNumber;
	}

	public BookingStatus getStatus() {
		return status;
	}

	public Instant getCancelledAt() {
		return cancelledAt;
	}

	public void cancel(Instant cancelledAt) {
		this.status = BookingStatus.CANCELLED;
		this.cancelledAt = cancelledAt;
	}
}
