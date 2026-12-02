package com.orca.backend.features.fuelstation.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

public record FuelStationListItemResponse(long id, String code, String name, String status, String address, long representativeId,
	String representativeName, String representativeCode, String imageUrl, BigDecimal currentFuelLiters,
	BigDecimal totalCapacityLiters, BigDecimal minimumPumpThresholdLiters, BigDecimal poTriggerLiters,
	Instant createdAtUtc) {
}
