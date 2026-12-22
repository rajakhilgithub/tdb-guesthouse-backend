package com.tdb.guesthouse.tdb_backend.roombooking.model;

import java.time.Instant;

import org.hibernate.annotations.Check;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "booking_idempotency")
@Check(name = "ck_booking_idempotency_response", constraints = """
		(booking_id is null and response_status is null and response_body is null)
		or (booking_id is not null and response_status is not null and response_body is not null)
		""")
public class BookingIdempotency {

	@Id
	@Column(name = "idempotency_key", length = 128)
	private String key;

	@Column(name = "request_fingerprint", nullable = false, length = 64)
	private String requestFingerprint;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "booking_id", foreignKey = @ForeignKey(name = "fk_booking_idempotency_booking"))
	private Booking booking;

	@Column(name = "response_status")
	private Integer responseStatus;

	@Lob
	@Column(name = "response_body")
	private String responseBody;

	protected BookingIdempotency() {
	}

	public String getRequestFingerprint() {
		return requestFingerprint;
	}

	public Integer getResponseStatus() {
		return responseStatus;
	}

	public String getResponseBody() {
		return responseBody;
	}
}
