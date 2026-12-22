package com.tdb.guesthouse.tdb_backend.roombooking.service;

import org.springframework.http.HttpStatus;

public class RoomBookingException extends RuntimeException {

	private final HttpStatus status;
	private final String code;

	public RoomBookingException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus getStatus() {
		return status;
	}

	public String getCode() {
		return code;
	}

	public static RoomBookingException notFound(String code, String message) {
		return new RoomBookingException(HttpStatus.NOT_FOUND, code, message);
	}

	public static RoomBookingException conflict(String code, String message) {
		return new RoomBookingException(HttpStatus.CONFLICT, code, message);
	}
}
