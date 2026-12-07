package com.orca.backend.features.postpaid.service;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("orca.postpaid")
public record PostpaidProperties(@DefaultValue("true") boolean localEnabled, @DefaultValue("Asia/Ho_Chi_Minh") String zone,
	@DefaultValue ClockSettings clock, @DefaultValue("7") int dueSoonDays, @DefaultValue("95") int depositThresholdPercent,
	@DefaultValue Demo demo) {

	public ZoneId zoneId() {
		return ZoneId.of(zone);
	}

	public record ClockSettings(String fixedInstant) {
		public Optional<Instant> fixed() {
			return fixedInstant == null || fixedInstant.isBlank() ? Optional.empty() : Optional.of(Instant.parse(fixedInstant.strip()));
		}
	}

	public record Demo(@DefaultValue("true") boolean seedEnabled, @DefaultValue("false") boolean resetEnabled) {
	}
}
