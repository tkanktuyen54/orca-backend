package com.orca.backend.features.fuelstation.dto.response;

import java.util.List;

public record FuelStationMutationResponse(long id, int version, Long draftRevisionId, FuelStationRevisionResponse revision,
	Workflow workflow,
	Long officialStationId) {

	public record Workflow(String state, List<String> availableActions) {
	}
}
