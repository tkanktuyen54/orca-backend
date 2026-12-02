package com.orca.backend.features.fuelstation.dto.request;

import java.util.List;

public record FuelStationBulkActionRequest(String action, List<Long> ids, Boolean allMatching, FuelStationListFilterRequest filters,
	List<Long> excludedIds, String reason) {
}
