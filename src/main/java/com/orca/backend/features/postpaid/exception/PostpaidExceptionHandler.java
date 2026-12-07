package com.orca.backend.features.postpaid.exception;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import com.orca.backend.features.postpaid.controller.PostpaidEndpoint;
import com.orca.backend.features.postpaid.dto.response.PostpaidErrorResponse;
import com.orca.backend.features.postpaid.dto.response.PostpaidErrorResponse.FieldError;

import tools.jackson.core.JacksonException;

/** Error envelope of the postpaid controllers (contract section Lỗi). */
@RestControllerAdvice(annotations = PostpaidEndpoint.class)
public class PostpaidExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(PostpaidExceptionHandler.class);
	private static final String INVALID_VALUE = "Giá trị không hợp lệ.";
	private static final String MISSING_VALUE = "Thiếu giá trị bắt buộc.";

	@ExceptionHandler(PostpaidException.class)
	ResponseEntity<PostpaidErrorResponse> postpaid(PostpaidException error) {
		return ResponseEntity.status(error.status()).body(error.body());
	}

	@ExceptionHandler(BindException.class)
	ResponseEntity<PostpaidErrorResponse> binding(BindException error) {
		Map<String, List<FieldError>> fields = new LinkedHashMap<>();
		error.getFieldErrors().forEach(field -> fields.putIfAbsent(field.getField(), invalid(INVALID_VALUE)));
		return postpaid(PostpaidException.invalid(fields));
	}

	@ExceptionHandler(HandlerMethodValidationException.class)
	ResponseEntity<PostpaidErrorResponse> methodValidation(HandlerMethodValidationException error) {
		Map<String, List<FieldError>> fields = new LinkedHashMap<>();
		error.getParameterValidationResults()
			.forEach(result -> fields.putIfAbsent(result.getMethodParameter().getParameterName(), invalid(INVALID_VALUE)));
		return postpaid(PostpaidException.invalid(fields));
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<PostpaidErrorResponse> typeMismatch(MethodArgumentTypeMismatchException error) {
		return postpaid(PostpaidException.invalid(error.getName(), INVALID_VALUE));
	}

	@ExceptionHandler(MissingServletRequestPartException.class)
	ResponseEntity<PostpaidErrorResponse> missingPart(MissingServletRequestPartException error) {
		return postpaid(PostpaidException.invalid(error.getRequestPartName(), MISSING_VALUE));
	}

	@ExceptionHandler(MissingServletRequestParameterException.class)
	ResponseEntity<PostpaidErrorResponse> missingParameter(MissingServletRequestParameterException error) {
		return postpaid(PostpaidException.invalid(error.getParameterName(), MISSING_VALUE));
	}

	/** A value that cannot be read is reported on its JSON field, for example {@code paidAt} without offset (K12); else no field. */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<PostpaidErrorResponse> unreadableBody(HttpMessageNotReadableException error) {
		for (Throwable cause = error.getCause(); cause != null; cause = cause.getCause()) {
			if (cause instanceof JacksonException jackson) {
				var field = jackson.getPath().stream().map(JacksonException.Reference::getPropertyName).filter(name -> name != null)
					.findFirst();
				if (field.isPresent()) {
					return postpaid(PostpaidException.invalid(field.get(), INVALID_VALUE));
				}
			}
		}
		return malformedRequest();
	}

	@ExceptionHandler({MissingRequestValueException.class, ServletRequestBindingException.class})
	ResponseEntity<PostpaidErrorResponse> malformedRequest() {
		return postpaid(PostpaidException.invalid(Map.of()));
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	ResponseEntity<PostpaidErrorResponse> oversizedUpload() {
		return postpaid(PostpaidException.fileTooLarge());
	}

	/** Spring's own 4xx errors keep their status as {@code Validation.Failed}; anything else is 500 {@code Postpaid.Unexpected}. */
	@ExceptionHandler(Exception.class)
	ResponseEntity<PostpaidErrorResponse> unexpected(Exception error) {
		if (error instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
			var failed = PostpaidError.VALIDATION_FAILED;
			return ResponseEntity.status(response.getStatusCode()).body(new PostpaidErrorResponse(false,
				response.getStatusCode().value(), failed.code(), failed.type(), failed.message(), Map.of()));
		}
		log.error("Unexpected postpaid error", error);
		return postpaid(PostpaidException.of(PostpaidError.UNEXPECTED));
	}

	private static List<FieldError> invalid(String message) {
		return List.of(new FieldError(PostpaidError.VALIDATION_FAILED.code(), message, Map.of()));
	}
}
