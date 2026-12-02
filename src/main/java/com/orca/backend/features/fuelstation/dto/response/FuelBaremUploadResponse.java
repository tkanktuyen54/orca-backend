package com.orca.backend.features.fuelstation.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.orca.backend.features.fuelstation.dto.FuelBaremPointDto;
import com.orca.backend.features.fuelstation.dto.FuelBaremReadingDto;

public record FuelBaremUploadResponse(String conversionMethod, int conversionMethodVersion, int pointCount,
	BigDecimal minHeightCm, BigDecimal maxHeightCm, BigDecimal minVolumeLiters, BigDecimal maxVolumeLiters,
	List<FuelBaremPointDto> points, @JsonInclude(Include.NON_NULL) FuelBaremReadingDto currentVolume, long fileDocumentId,
	String originalFileName, String contentType, long size, Instant uploadedAt, Instant expiresAt,
	String sourceContentHash) {
}
