package com.orca.backend.features.fuelstation.exception;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import com.orca.backend.features.fuelstation.controller.FuelStationEndpoint;
import com.orca.backend.features.fuelstation.dto.response.FuelStationErrorResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationErrorResponse.FieldError;
import com.orca.backend.features.fuelstation.exception.FuelStationException;

@RestControllerAdvice(annotations = FuelStationEndpoint.class)
public class FuelStationExceptionHandler {

	@ExceptionHandler(FuelStationException.class)
	ResponseEntity<FuelStationErrorResponse> fuelError(FuelStationException error) {
		return ResponseEntity.status(error.status()).body(error.body());
	}

	@ExceptionHandler(BindException.class)
	ResponseEntity<FuelStationErrorResponse> binding(BindException error) {
		Map<String, List<FieldError>> fields = new LinkedHashMap<>();
		for (var field : error.getFieldErrors()) {
			fields.putIfAbsent(field.getField(), List.of(new FieldError("Validation.Failed",
				"Invalid value for " + field.getField() + ".", Map.of())));
		}
		return fuelError(new FuelStationException(HttpStatus.BAD_REQUEST, "Validation.Failed", "Validation",
			"Some fields are invalid.", fields));
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<FuelStationErrorResponse> typeMismatch(MethodArgumentTypeMismatchException error) {
		return fuelError(FuelStationException.invalidParameter(error.getName(), "The parameter has an invalid value."));
	}

	@ExceptionHandler(MissingServletRequestPartException.class)
	ResponseEntity<FuelStationErrorResponse> missingPart(MissingServletRequestPartException error) {
		return fuelError(FuelStationException.invalidParameter(error.getRequestPartName(), "A required part is missing."));
	}

	@ExceptionHandler({HttpMessageNotReadableException.class, ServletRequestBindingException.class})
	ResponseEntity<FuelStationErrorResponse> malformedRequest() {
		return fuelError(new FuelStationException(HttpStatus.BAD_REQUEST, "Validation.Failed", "Validation",
			"The request is malformed or has a missing required value.", Map.of()));
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	ResponseEntity<FuelStationErrorResponse> oversizedUpload() {
		return fuelError(new FuelStationException(HttpStatus.PAYLOAD_TOO_LARGE, "Document.FileTooLarge", "Validation",
			"The upload exceeds the permitted size.", Map.of()));
	}
}
