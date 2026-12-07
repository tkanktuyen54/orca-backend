package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;

public enum PaymentType {
	PARTIAL("partial"), FULL("full");

	private final String value;

	PaymentType(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	public static PaymentType fromValue(String value) {
		for (var item : values()) {
			if (item.value.equals(value)) {
				return item;
			}
		}
		throw new IllegalArgumentException("Unknown PaymentType: " + value);
	}
}
