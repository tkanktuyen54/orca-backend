package com.orca.backend.features.fuelstation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.jdbc.support.GeneratedKeyHolder;

final class FuelJdbcSupport {
	private FuelJdbcSupport() {
	}

	// The feature writes and queries database timestamps as UTC wall-clock values.
	static LocalDateTime databaseTime(Instant value) {
		return LocalDateTime.ofInstant(value, ZoneOffset.UTC);
	}

	static Instant instant(ResultSet row, String column) throws SQLException {
		return row.getObject(column, LocalDateTime.class).toInstant(ZoneOffset.UTC);
	}

	static long insert(StatementSpec statement) {
		var keys = new GeneratedKeyHolder();
		statement.update(keys, "id");
		return keys.getKey().longValue();
	}
}
