package com.orca.backend.features.postpaid.dto;

import java.time.Instant;

public record PostpaidActivityDto(long id, MutationAction action, String content, PostpaidActorRefDto actor, Instant occurredAt,
	PostpaidActivityMetadataDto metadata) {
}
