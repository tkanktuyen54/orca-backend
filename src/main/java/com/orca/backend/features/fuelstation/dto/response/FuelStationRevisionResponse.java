package com.orca.backend.features.fuelstation.dto.response;

import java.time.Instant;

public record FuelStationRevisionResponse(long id, int no, String revisionHash, Instant submittedAtUtc) {
}
