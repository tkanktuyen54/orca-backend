package com.orca.backend.features.postpaid.dto;

public record PostpaidSupplierRefDto(long id, String code, String name, boolean hasDeposit, Long depositAmount,
	PaymentTermBasis paymentTermBasis, int paymentTermDays) {
}
