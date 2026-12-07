package com.orca.backend.features.postpaid.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record PostpaidPeriodDetailDto(@JsonUnwrapped PostpaidPeriodSummaryDto summary, PaymentTermBasis paymentTermBasis,
	int paymentTermDays, LocalDate invoiceDate, Instant updatedAt, PostpaidActorRefDto updatedBy, PostpaidProgressDto progress,
	List<PostpaidPurchaseOrderDto> purchaseOrders, List<PostpaidDocumentDto> documents, List<PostpaidPaymentDto> payments) {
}
