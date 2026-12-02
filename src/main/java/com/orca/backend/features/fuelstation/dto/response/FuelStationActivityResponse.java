package com.orca.backend.features.fuelstation.dto.response;

import java.time.Instant;

public record FuelStationActivityResponse(String action, String status, Long actorId, String actorName, String reason,
	Instant occurredAtUtc) {
}
