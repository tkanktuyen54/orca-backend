package com.orca.backend.features.postpaid.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

public record PostpaidPeriodSummaryDto(Long id, long supplierId, PostpaidFlow flow, YearMonth month, PeriodStatus status,
	boolean isTentative, LocalDate startDate, LocalDate endDate, Instant closedAt, PostpaidActorRefDto closedBy, long totalAmount,
	long paidAmount, long remainingAmount, LocalDate dueDate, DueState dueState, Integer daysUntilDue, int purchaseOrderCount,
	int documentCount, int paymentCount, int version, List<PeriodAction> availableActions) {
}
