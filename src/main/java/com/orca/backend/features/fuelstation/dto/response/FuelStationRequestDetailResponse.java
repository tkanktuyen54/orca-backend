package com.orca.backend.features.fuelstation.dto.response;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record FuelStationRequestDetailResponse(long id, long businessRequestId, String requestCode, String code, String status,
	String workflowState, int version, Long draftRevisionId, Long latestRevisionId, String latestRevisionHash,
	Long officialStationId, Long facilityId, String reason, long createdById, String createdByDisplayName,
	Instant createdAtUtc, Instant updatedAtUtc, List<String> availableActions, String detailUrl,
	@JsonUnwrapped FuelStationProfileResponse profile) {
}
