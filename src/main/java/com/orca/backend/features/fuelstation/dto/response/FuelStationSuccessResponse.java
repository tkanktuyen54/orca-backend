package com.orca.backend.features.fuelstation.dto.response;

public record FuelStationSuccessResponse<T>(boolean isSuccess, T data) {
}
