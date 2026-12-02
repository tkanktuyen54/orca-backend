package com.orca.backend.features.fuelstation.dto;

import java.math.BigDecimal;

public record FuelBaremPointDto(int sortOrder, BigDecimal heightCm, BigDecimal volumeLiters) {
}
