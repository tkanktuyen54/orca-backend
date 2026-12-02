package com.orca.backend.features.fuelstation.dto.response;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record FuelStationDetailResponse(long id, long facilityId, String code, String status, long sourceRequestId,
	@JsonUnwrapped FuelStationProfileResponse profile, Instant createdAtUtc, Instant updatedAtUtc) {
}
