package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;

public enum PostpaidFlow {
	PURCHASE("purchase");

	public static final String EXTERNAL_SUPPLY = "external-supply";

	private final String value;

	PostpaidFlow(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	/** Reads a {@code flow} query or body value; a missing or blank value means {@code purchase} (D1). */
	public static PostpaidFlow parse(String raw) {
		if (raw == null || raw.isBlank() || PURCHASE.value.equals(raw)) {
			return PURCHASE;
		}
		throw PostpaidException.of(EXTERNAL_SUPPLY.equals(raw) ? PostpaidError.FLOW_NOT_SUPPORTED : PostpaidError.FLOW_INVALID);
	}

	public static PostpaidFlow fromValue(String value) {
		if (PURCHASE.value.equals(value)) {
			return PURCHASE;
		}
		throw new IllegalArgumentException("Unknown PostpaidFlow: " + value);
	}
}
