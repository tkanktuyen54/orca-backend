package com.orca.backend.features.postpaid.dto;

import java.time.Instant;

public record PostpaidNotificationDto(long id, MutationAction action, String module, String feature, String content, long supplierId,
	long periodId, PostpaidActorRefDto actor, boolean isRead, Instant createdAt) {
}
