package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;

public enum PeriodAction {
	CLOSE("close"), UPDATE_CLOSING("updateClosing"), RECORD_PAYMENT("recordPayment"), UPDATE_PAYMENT("updatePayment"), VIEW_ACTIVITY(
		"viewActivity");

	private final String value;

	PeriodAction(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	public static PeriodAction fromValue(String value) {
		for (var item : values()) {
			if (item.value.equals(value)) {
				return item;
			}
		}
		throw new IllegalArgumentException("Unknown PeriodAction: " + value);
	}
}
