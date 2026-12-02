package com.orca.backend.features.fuelstation.dto.response;

import java.util.List;
import java.util.Map;

public record FuelStationErrorResponse(boolean isSuccess, int statusCode, String errorCode, String errorType, String message,
	Map<String, List<FieldError>> fieldErrors) {

	public record FieldError(String code, String message, Map<String, ?> metadata) {
	}
}
