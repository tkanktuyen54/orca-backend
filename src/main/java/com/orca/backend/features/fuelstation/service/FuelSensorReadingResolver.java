package com.orca.backend.features.fuelstation.service;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;

import com.orca.backend.features.fuelstation.dto.FuelBaremReadingDto;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.service.FuelStationLookupService.Sensor;

/** Local iGAS fixture rules shared by the sensor check, barem tools and submission. */
final class FuelSensorReadingResolver {

	static final String VENDOR = "igas";
	static final long READING_AGE_SECONDS = 60;

	private FuelSensorReadingResolver() {
	}

	static Sensor require(String vendor, String externalId, String vendorField, String idField) {
		if (externalId == null || externalId.isBlank()) {
			throw FuelStationException.validation(idField, "IgasSensor.SensorExternalIdRequired",
				"The iGAS sensor external ID is required.", Map.of());
		}
		if (vendor == null || !VENDOR.equals(vendor.strip().toLowerCase(Locale.ROOT))) {
			throw FuelStationException.validation(vendorField, "IgasSensor.VendorInvalid", "The sensor vendor is invalid.",
				Map.of());
		}
		return FuelStationLookupService.sensor(externalId.strip()).orElseThrow(FuelSensorCheckService::notFound);
	}

	/** Returns the current reading or rejects offline sensors and sensors that have not reported yet. */
	static FuelBaremReadingDto requireReading(Sensor sensor, String field, Instant checkedAt) {
		if (!sensor.online()) {
			throw FuelStationException.validation(field, "InternalFuelStationRequest.SensorNotOnline",
				"The sensor is offline. Contact iGAS to check the sensor or API.", Map.of());
		}
		if (sensor.heightCm() == null) {
			throw FuelStationException.validation(field, "InternalFuelStationRequest.SensorReadingRequired",
				"The sensor has not reported a reading yet.", Map.of());
		}
		return new FuelBaremReadingDto(VENDOR, sensor.sensorExternalId(), checkedAt, measuredAt(checkedAt), sensor.heightCm(),
			null);
	}

	static Instant measuredAt(Instant checkedAt) {
		return checkedAt.minusSeconds(READING_AGE_SECONDS);
	}

	static FuelBaremReadingDto withVolume(FuelBaremReadingDto reading, FuelBaremCurveModel curve, String field) {
		return new FuelBaremReadingDto(reading.vendor(), reading.externalSensorKey(), reading.checkedAtUtc(),
			reading.measuredAtUtc(), reading.currentHeightCm(), curve.volumeAt(reading.currentHeightCm(), field));
	}
}
