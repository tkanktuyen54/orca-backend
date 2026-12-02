package com.orca.backend.features.fuelstation.dto;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonAlias;

public record FuelStationProposalDto(String name, Location location, Long representativeEmployeeId, Long imageFileId,
	String note, PoInput poTriggerConfig, List<TankInput> tanks, String reason) {

	public String address() {
		return location == null || location.address() == null ? null : location.address().display();
	}

	public TankInput tank() {
		return tanks == null || tanks.isEmpty() ? null : tanks.getFirst();
	}

	public Long baremFileId() {
		return tank() == null ? null : tank().baremFileId();
	}

	public record Location(Address address) {
	}

	public record Address(String addressLine1, String fullAddress) {
		public String display() {
			return fullAddress == null || fullAddress.isBlank() ? addressLine1 : fullAddress;
		}
	}

	public record PoInput(BigDecimal averageDailyDispensingLiters, Integer supplierLeadTimeDays,
		BigDecimal minimumStockLiters) {
	}

	public record SensorInput(String vendor, @JsonAlias("sensorExternalId") String externalSensorKey) {
	}

	public record ThresholdInput(String mode, BigDecimal liters, BigDecimal heightCm) {
	}

	public record TankInput(String operation, Long tankId, String name, BigDecimal capacityLiters,
		SensorInput sensor, Long baremFileId, ThresholdInput minimumPumpThreshold) {
	}
}
