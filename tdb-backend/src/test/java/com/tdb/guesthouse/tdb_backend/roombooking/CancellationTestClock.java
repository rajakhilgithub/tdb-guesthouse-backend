package com.tdb.guesthouse.tdb_backend.roombooking;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

final class CancellationTestClock extends Clock {

	static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");
	static final LocalDate STAY_DATE = LocalDate.of(2027, 5, 2);
	static final Instant CHECK_IN = STAY_DATE.atTime(LocalTime.of(14, 0)).atZone(BUSINESS_ZONE).toInstant();
	static final Instant BEFORE_CHECK_IN = CHECK_IN.minusSeconds(60);

	private final AtomicReference<Instant> time;
	private final ZoneId zone;

	private CancellationTestClock(AtomicReference<Instant> time, ZoneId zone) {
		this.time = time;
		this.zone = zone;
	}

	void set(Instant instant) {
		time.set(instant);
	}

	@Override
	public Instant instant() {
		return time.get();
	}

	@Override
	public ZoneId getZone() {
		return zone;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		return new CancellationTestClock(time, zone);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Config {

		@Bean
		@Primary
		CancellationTestClock cancellationTestClock() {
			return new CancellationTestClock(new AtomicReference<>(BEFORE_CHECK_IN), BUSINESS_ZONE);
		}
	}
}
