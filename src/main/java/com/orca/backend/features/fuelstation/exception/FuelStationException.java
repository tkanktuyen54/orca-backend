package com.orca.backend.features.fuelstation.exception;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;

import com.orca.backend.features.fuelstation.dto.response.FuelStationErrorResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationErrorResponse.FieldError;

public final class FuelStationException extends RuntimeException {

	private final HttpStatus status;
	private final String code;
	private final String type;
	private final Map<String, List<FieldError>> fieldErrors;

	public FuelStationException(HttpStatus status, String code, String type, String message,
		Map<String, List<FieldError>> fieldErrors) {
		super(message);
		this.status = status;
		this.code = code;
		this.type = type;
		this.fieldErrors = Map.copyOf(fieldErrors);
	}

	public static FuelStationException validation(String field, String code, String message, Map<String, ?> metadata) {
		return new FuelStationException(HttpStatus.BAD_REQUEST, code, "Validation", message,
			Map.of(field, List.of(new FieldError(code, message, metadata))));
	}

	public static FuelStationException invalidParameter(String field, String message) {
		return validation(field, "Validation.Failed", message, Map.of());
	}

	public static FuelStationException forbidden() {
		return new FuelStationException(HttpStatus.FORBIDDEN, "AuthZ.PermissionMissing", "Forbidden",
			"You do not have permission to perform this operation.", Map.of());
	}

	public static FuelStationException notFound(String code, String message) {
		return new FuelStationException(HttpStatus.NOT_FOUND, code, "NotFound", message, Map.of());
	}

	public static FuelStationException conflict(String code, String message) {
		return new FuelStationException(HttpStatus.CONFLICT, code, "Conflict", message, Map.of());
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

	public FuelStationErrorResponse body() {
		return new FuelStationErrorResponse(false, status.value(), code, type, getMessage(), fieldErrors);
	}
}
