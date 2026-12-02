package com.orca.backend.features.fuelstation.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;

public record FuelSensorCheckRequest(String vendor, @JsonAlias("externalSensorKey") String sensorExternalId) {
}
