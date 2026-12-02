package com.orca.backend.features.fuelstation.dto.response;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.Location;

public record FuelStationProfileResponse(String name, Location location, FuelRepresentativeResponse representative, String note,
	Long imageFileId,
	String imageUrl, PoTriggerView poTriggerConfig, BigDecimal totalCapacityLiters, BigDecimal currentVolumeLiters,
	List<TankView> tanks) {

	public record PoTriggerView(BigDecimal averageDailyDispensingLiters, Integer supplierLeadTimeDays,
		BigDecimal minimumStockLiters, BigDecimal triggerLiters) {
	}

	public record TankView(Long id, String code, String name, BigDecimal capacityLiters, BigDecimal currentVolumeLiters,
		boolean isActive, SensorView sensor, BaremSummary barem, ThresholdView minimumPumpThreshold) {
	}

	/** {@code vendor} is set only without a check result, which already carries it. */
	public record SensorView(@JsonInclude(Include.NON_NULL) String vendor, String externalSensorKey,
		@JsonUnwrapped FuelSensorCheckResponse check) {
	}

	public record BaremSummary(long sourceFileDocumentId, String sourceFileName, int pointCount, BigDecimal minHeightCm,
		BigDecimal maxHeightCm, BigDecimal minVolumeLiters, BigDecimal maxVolumeLiters) {
	}

	public record ThresholdView(String mode, BigDecimal liters, BigDecimal heightCm) {
	}
}
