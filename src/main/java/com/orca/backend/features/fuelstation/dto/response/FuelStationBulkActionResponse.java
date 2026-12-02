package com.orca.backend.features.fuelstation.dto.response;

import java.util.List;

public record FuelStationBulkActionResponse(int totalCount, int succeededCount, int skippedCount, List<Long> succeededIds,
	List<BulkSkipped> skipped) {

	public record BulkSkipped(long id, String code, String status, String errorCode) {
	}
}
