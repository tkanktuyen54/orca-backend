package com.orca.backend.features.postpaid.dto;

import com.fasterxml.jackson.annotation.JsonValue;

public enum PaymentTermBasis {
	MONTH_END("monthEnd"), CLOSING_DATE("closingDate"), INVOICE_DATE("invoiceDate");

	private final String value;

	PaymentTermBasis(String value) {
		this.value = value;
	}

	@JsonValue
	public String value() {
		return value;
	}

	public static PaymentTermBasis fromValue(String value) {
		for (var item : values()) {
			if (item.value.equals(value)) {
				return item;
			}
		}
		throw new IllegalArgumentException("Unknown PaymentTermBasis: " + value);
	}
}
