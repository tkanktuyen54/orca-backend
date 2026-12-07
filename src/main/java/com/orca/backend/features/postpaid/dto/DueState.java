package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;

public enum DueState {
	NONE("none"), NORMAL("normal"), DUE_SOON("dueSoon"), OVERDUE("overdue");

	private final String value;

	DueState(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	public static DueState fromValue(String value) {
		for (var item : values()) {
			if (item.value.equals(value)) {
				return item;
			}
		}
		throw new IllegalArgumentException("Unknown DueState: " + value);
	}
}
