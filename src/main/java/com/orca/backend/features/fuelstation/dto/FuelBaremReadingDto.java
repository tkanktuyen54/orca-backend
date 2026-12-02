package com.orca.backend.features.fuelstation.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record FuelBaremReadingDto(String vendor, String externalSensorKey, Instant checkedAtUtc, Instant measuredAtUtc,
	BigDecimal currentHeightCm, BigDecimal currentVolumeLiters) {
}
