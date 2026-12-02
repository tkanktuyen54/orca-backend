package com.orca.backend.features.fuelstation.dto.response;

import java.util.List;

import com.orca.backend.features.fuelstation.dto.FuelStationPermissionsDto;

public record FuelStationLookupResponse(String branchCode, ActorSummary actor, FuelStationPermissionsDto permissions,
	List<FuelRepresentativeResponse> representatives, String sensorMode) {

	public record ActorSummary(long id, String name) {
	}
}
