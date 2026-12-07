package com.orca.backend.features.postpaid.exception;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.response.PostpaidErrorResponse;
import com.orca.backend.features.postpaid.dto.response.PostpaidErrorResponse.FieldError;

public final class PostpaidException extends RuntimeException {

	private final PostpaidError error;
	private final Map<String, List<FieldError>> fieldErrors;

	private PostpaidException(PostpaidError error, Map<String, List<FieldError>> fieldErrors) {
		super(error.message());
		this.error = error;
		this.fieldErrors = Map.copyOf(fieldErrors);
	}

	/** Error on its default field from {@link PostpaidError#field()}, if any, without metadata. */
	public static PostpaidException of(PostpaidError error) {
		return error.field() == null ? new PostpaidException(error, Map.of()) : of(error, error.field(), Map.of());
	}

	public static PostpaidException of(PostpaidError error, Map<String, ?> metadata) {
		return of(error, error.field(), metadata);
	}

	/** Error on {@code field}, for example {@code DocumentNotFound} on {@code documentIds} while attaching. */
	public static PostpaidException of(PostpaidError error, String field, Map<String, ?> metadata) {
		return new PostpaidException(error, Map.of(field, List.of(new FieldError(error.code(), error.message(), metadata))));
	}

	/** Field errors found in one validation step: one error keeps its code, several become {@code Validation.Failed}. */
	public static PostpaidException fields(List<PostpaidException> errors) {
		if (errors.size() == 1) {
			return errors.getFirst();
		}
		Map<String, List<FieldError>> fields = new LinkedHashMap<>();
		errors.forEach(error -> error.fieldErrors.forEach((field, list) -> fields.merge(field, list,
			(left, right) -> Stream.concat(left.stream(), right.stream()).toList())));
		return invalid(fields);
	}

	public static PostpaidException invalid(String field, String message) {
		return invalid(Map.of(field, List.of(new FieldError(PostpaidError.VALIDATION_FAILED.code(), message, Map.of()))));
	}

	public static PostpaidException invalid(Map<String, List<FieldError>> fieldErrors) {
		return new PostpaidException(PostpaidError.VALIDATION_FAILED, fieldErrors);
	}

	/** 413 on {@code file} with the upload limits as metadata. */
	public static PostpaidException fileTooLarge() {
		return of(PostpaidError.FILE_TOO_LARGE, Map.of("maxFileSizeBytes", PostpaidApiContract.MAX_FILE_SIZE_BYTES, "allowedExtensions",
			PostpaidApiContract.UPLOAD_EXTENSIONS));
	}

	public static PostpaidException forbidden() {
		return of(PostpaidError.PERMISSION_MISSING);
	}

	public PostpaidError error() {
		return error;
	}

	public HttpStatus status() {
		return error.status();
	}

	public String code() {
		return error.code();
	}

	public Map<String, List<FieldError>> fieldErrors() {
		return fieldErrors;
	}

	public PostpaidErrorResponse body() {
		return new PostpaidErrorResponse(false, error.status().value(), error.code(), error.type(), getMessage(), fieldErrors);
	}
}
