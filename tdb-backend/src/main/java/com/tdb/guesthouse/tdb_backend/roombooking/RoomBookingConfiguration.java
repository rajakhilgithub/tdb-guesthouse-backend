package com.tdb.guesthouse.tdb_backend.roombooking;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RoomBookingConfiguration {

	@Bean
	Clock businessClock() {
		return Clock.system(ZoneId.of("Asia/Kolkata"));
	}
}
