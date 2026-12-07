package com.orca.backend.features.postpaid.dto;

import java.time.Instant;
import java.util.List;

public record PostpaidPaymentDto(long id, int no, PaymentType type, long amount, Instant paidAt, PostpaidActorRefDto recordedBy,
	Instant recordedAt, PostpaidActorRefDto updatedBy, Instant updatedAt, List<PeriodAction> availableActions) {
}
