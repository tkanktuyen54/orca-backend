package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;

public enum PeriodStatus {
	OPEN("open"), SETTLED("settled"), OVERDUE("overdue"), PARTIALLY_PAID("partiallyPaid"), UNPAID("unpaid");

	private final String value;

	PeriodStatus(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	public static PeriodStatus fromValue(String value) {
		for (var item : values()) {
			if (item.value.equals(value)) {
				return item;
			}
		}
		throw new IllegalArgumentException("Unknown PeriodStatus: " + value);
	}
}
