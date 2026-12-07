package com.orca.backend.features.postpaid.dto;

import java.time.Instant;

public record PostpaidPurchaseOrderDto(long id, String code, Instant orderedAt, PostpaidResponsibleDto responsible, long amount) {
}
