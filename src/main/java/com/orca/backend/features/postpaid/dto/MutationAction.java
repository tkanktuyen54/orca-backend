package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;

public enum MutationAction {
	CLOSE("close"), UPDATE_CLOSING("updateClosing"), RECORD_PAYMENT("recordPayment"), UPDATE_PAYMENT("updatePayment");

	private final String value;

	MutationAction(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	public static MutationAction fromValue(String value) {
		for (var item : values()) {
			if (item.value.equals(value)) {
				return item;
			}
		}
		throw new IllegalArgumentException("Unknown MutationAction: " + value);
	}
}
