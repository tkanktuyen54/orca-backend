package com.orca.backend.features.postpaid.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;

@Component
public class PostpaidTime {

	private final Clock clock;
	private final ZoneId zone;

	public PostpaidTime(Clock postpaidClock, PostpaidProperties properties) {
		this.clock = postpaidClock;
		this.zone = properties.zoneId();
	}

	// Columns are DATETIME(6), so instants are kept at microsecond precision to read back unchanged.
	public Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	public LocalDate today() {
		return dateOf(now());
	}

	public YearMonth currentMonth() {
		return YearMonth.from(today());
	}

	public ZoneId zone() {
		return zone;
	}

	public LocalDate dateOf(Instant instant) {
		return LocalDate.ofInstant(instant, zone);
	}

	public Instant startOf(LocalDate date) {
		return date.atStartOfDay(zone).toInstant();
	}
}
