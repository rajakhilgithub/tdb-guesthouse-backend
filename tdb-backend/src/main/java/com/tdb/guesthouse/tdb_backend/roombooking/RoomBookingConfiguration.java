package com.tdb.guesthouse.tdb_backend.roombooking;

import java.time.Clock;
import java.time.ZoneId;
import javax.sql.DataSource;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.sql.init.SqlDataSourceScriptDatabaseInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import com.tdb.guesthouse.tdb_backend.roombooking.migration.ReceiptDatabaseInitializer;

@Configuration
public class RoomBookingConfiguration {

	@Bean
	Clock businessClock() {
		return Clock.system(ZoneId.of("Asia/Kolkata"));
	}

	@Bean
	SqlDataSourceScriptDatabaseInitializer dataSourceScriptDatabaseInitializer(DataSource dataSource) {
		return new ReceiptDatabaseInitializer(dataSource);
	}

	@Bean
	ApplicationRunner initializeGuestHouseCodeAllocator(JdbcTemplate jdbc) {
		return arguments -> jdbc.update("""
				MERGE INTO guest_house_code_allocator target
				USING (VALUES (1, 0)) source(id, last_sequence)
				ON target.id = source.id
				WHEN NOT MATCHED THEN INSERT (id, last_sequence)
				VALUES (source.id, source.last_sequence)
				""");
	}
}
