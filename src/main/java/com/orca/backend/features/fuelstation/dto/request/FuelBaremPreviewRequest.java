package com.orca.backend.features.fuelstation.dto.request;

import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.SensorInput;

public record FuelBaremPreviewRequest(Long fileAttachmentId, SensorInput sensor) {
}
