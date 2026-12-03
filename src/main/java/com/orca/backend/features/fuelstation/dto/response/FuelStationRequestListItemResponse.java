package com.orca.backend.features.fuelstation.dto.response;

import java.time.Instant;
import java.util.List;

public record FuelStationRequestListItemResponse(long id, long businessRequestId, String code, String name, String status,
	String workflowState, int version, long createdById, String createdByDisplayName, String createdByUsername,
	Instant createdAtUtc, Instant updatedAtUtc, List<String> availableActions, String detailUrl) {
}
