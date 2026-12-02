package com.orca.backend.features.task.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record TaskRequest(
	@NotBlank @Size(max = 120) String title,
	@NotNull Boolean completed
) {
}
