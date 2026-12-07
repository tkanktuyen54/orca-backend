package com.orca.backend.features.postpaid.dto;

public record PostpaidProgressDto(long paidAmount, long remainingAmount, int paidPercent, int remainingPercent,
	boolean isOverdue) {
}
