package com.orca.backend.features.postpaid.dto.response;

import java.time.Instant;
import java.time.LocalDate;

public record PostpaidDemoResetResponse(Instant seededAt, LocalDate today) {
}
