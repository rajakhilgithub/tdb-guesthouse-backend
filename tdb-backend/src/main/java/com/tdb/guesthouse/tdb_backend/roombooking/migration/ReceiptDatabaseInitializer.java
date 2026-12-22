package com.tdb.guesthouse.tdb_backend.roombooking.migration;

import javax.sql.DataSource;

import org.springframework.boot.autoconfigure.sql.init.SqlDataSourceScriptDatabaseInitializer;
import org.springframework.boot.sql.init.AbstractScriptDatabaseInitializer.Scripts;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.boot.sql.init.DatabaseInitializationSettings;

public class ReceiptDatabaseInitializer extends SqlDataSourceScriptDatabaseInitializer {

	public ReceiptDatabaseInitializer(DataSource dataSource) {
		super(dataSource, initializationSettings());
	}

	@Override
	protected void runScripts(Scripts scripts) {
		ReceiptSchemaUpgrade.apply(getDataSource());
	}

	private static DatabaseInitializationSettings initializationSettings() {
		DatabaseInitializationSettings settings = new DatabaseInitializationSettings();
		settings.setMode(DatabaseInitializationMode.ALWAYS);
		return settings;
	}
}
