package com.orca.backend.features.postpaid.dto;

import java.time.Instant;

public record PostpaidDocumentDto(long id, String fileName, String contentType, long size, Instant uploadedAt,
	PostpaidActorRefDto uploadedBy, String downloadUrl) {
}
