package com.orca.backend.features.fuelstation.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

public record FuelSensorCheckResponse(String vendor, String sensorExternalId, @JsonInclude(Include.NON_NULL) String code,
	@JsonInclude(Include.NON_NULL) String name, boolean isConnected, String status, Instant checkedAtUtc,
	Instant lastReadingAtUtc, long responseTimeMs, BigDecimal lastHeightCm, BigDecimal lastVolumeLiters,
	String messageCode, String message, boolean isLinked) {
}
