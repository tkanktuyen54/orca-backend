package com.orca.backend.features.fuelstation.dto.response;

public record FuelRepresentativeResponse(long employeeId, String employeeCode, String fullName, String positionTitle,
	String avatarUrl) {
}
