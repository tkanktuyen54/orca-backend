package com.orca.backend.features.fuelstation.dto.request;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

public record FuelStationListFilterRequest(Integer page, Integer pageSize, String search, String status, Long representativeId,
	String address, BigDecimal currentFuelLiters, BigDecimal totalCapacityLiters,
	BigDecimal minimumPumpThresholdLiters, BigDecimal poTriggerLiters, String createdById,
	@DateTimeFormat(iso = ISO.DATE) LocalDate createdFrom, @DateTimeFormat(iso = ISO.DATE) LocalDate createdTo,
	Boolean includeApproved) {
}
