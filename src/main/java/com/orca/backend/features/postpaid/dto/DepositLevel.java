package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;

public enum DepositLevel {
	NORMAL("normal"), WARNING("warning"), EXCEEDED("exceeded");

	private final String value;

	DepositLevel(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	public static DepositLevel fromValue(String value) {
		for (var item : values()) {
			if (item.value.equals(value)) {
				return item;
			}
		}
		throw new IllegalArgumentException("Unknown DepositLevel: " + value);
	}
}
