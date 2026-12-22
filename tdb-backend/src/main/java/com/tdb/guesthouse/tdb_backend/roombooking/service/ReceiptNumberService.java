package com.tdb.guesthouse.tdb_backend.roombooking.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouse;
import com.tdb.guesthouse.tdb_backend.roombooking.model.ReceiptCounter;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.GuestHouseRepository;
import com.tdb.guesthouse.tdb_backend.roombooking.repository.ReceiptCounterRepository;

@Service
public class ReceiptNumberService {

	private static final int MAX_SEQUENCE = 999_999;

	private final ReceiptCounterRepository counterRepository;
	private final GuestHouseRepository guestHouseRepository;
	private final Clock clock;

	public ReceiptNumberService(
			ReceiptCounterRepository counterRepository,
			GuestHouseRepository guestHouseRepository,
			Clock clock) {
		this.counterRepository = counterRepository;
		this.guestHouseRepository = guestHouseRepository;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public String allocate(UUID guestHouseId, Instant createdAt) {
		int financialYearStart = financialYearStart(createdAt);
		ReceiptCounter counter = counterRepository.findForUpdate(guestHouseId, financialYearStart).orElse(null);
		if (counter == null) {
			GuestHouse guestHouse = guestHouseRepository.findByIdForReceiptInitialization(guestHouseId)
					.orElseThrow(() -> new IllegalStateException("Booking guest house could not be loaded"));
			counter = counterRepository.findForUpdate(guestHouseId, financialYearStart).orElse(null);
			if (counter == null) {
				counter = counterRepository.saveAndFlush(new ReceiptCounter(guestHouse, financialYearStart, 1));
				return format(guestHouse.getCode(), financialYearStart, 1);
			}
		}

		if (counter.getLastSequence() >= MAX_SEQUENCE) {
			throw RoomBookingException.conflict(
					"RECEIPT_SEQUENCE_EXHAUSTED",
					"The receipt sequence for this guest house and financial year is exhausted");
		}
		counter.increment();
		return format(counter.getGuestHouse().getCode(), financialYearStart, counter.getLastSequence());
	}

	private int financialYearStart(Instant createdAt) {
		LocalDate businessDate = createdAt.atZone(clock.getZone()).toLocalDate();
		return businessDate.getMonthValue() >= 4 ? businessDate.getYear() : businessDate.getYear() - 1;
	}

	private String format(String guestHouseCode, int financialYearStart, int sequence) {
		String financialYear = String.format(
				Locale.ROOT, "%04d-%02d", financialYearStart, (financialYearStart + 1) % 100);
		return "%s/%s/%06d".formatted(guestHouseCode, financialYear, sequence);
	}
}
