package com.orca.backend.features.fuelstation.dto.request;

import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto;

public record FuelStationDraftMutationRequest(Integer version, Long draftRevisionId, FuelStationProposalDto changes) {
}
