package com.orca.backend.features.postpaid.dto;

import java.time.YearMonth;

public record PostpaidMonthSummaryDto(YearMonth month, int year, int monthNumber, MonthStatus status, long totalAmount,
	int periodCount, boolean isCurrentMonth) {
}
