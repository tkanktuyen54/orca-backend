package com.orca.backend.features.fuelstation.dto.response;

import java.util.List;

public record FuelStationRequestPageResponse<T>(List<T> items, long totalCount, int page, int pageSize, long pendingCount) {
}
