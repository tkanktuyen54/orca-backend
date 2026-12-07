package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;

public enum MonthStatus {
	NO_TRANSACTION("noTransaction"), OVERDUE("overdue"), IN_PROGRESS("inProgress"), COMPLETED("completed");

	private final String value;

	MonthStatus(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	public static MonthStatus fromValue(String value) {
		for (var item : values()) {
			if (item.value.equals(value)) {
				return item;
			}
		}
		throw new IllegalArgumentException("Unknown MonthStatus: " + value);
	}
}
