package com.orca.backend.features.fuelstation.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.fuelstation.dto.response.FuelSensorCheckResponse;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.service.FuelStationLookupService.Sensor;

/**
 * Local iGAS connection check shared by {@code POST S/sensors/igas/check} and the detail profiles.
 * Bad device states are reported through {@code status} and {@code messageCode}, never as errors.
 */
@Service
public class FuelSensorCheckService {

	private final FuelStationRepository stations;
	private final FuelDocumentRepository documents;
	private final FuelDocumentAccessService access;
	private final Clock clock = Clock.systemUTC();

	FuelSensorCheckService(FuelStationRepository stations, FuelDocumentRepository documents, FuelDocumentAccessService access) {
		this.stations = stations;
		this.documents = documents;
		this.access = access;
	}

	/**
	 * Checks a sensor. Liters are converted with {@code baremFileId} when given (a request's curve), otherwise
	 * with the barem of the official station linked to the sensor.
	 *
	 * @throws FuelStationException {@code IgasSensor.NotFound} (404) when the sensor key is unknown
	 */
	@Transactional(readOnly = true)
	public FuelSensorCheckResponse check(String externalSensorKey, Long baremFileId) {
		long started = System.nanoTime();
		Sensor sensor = FuelStationLookupService.sensor(externalSensorKey == null ? "" : externalSensorKey.strip())
			.orElseThrow(FuelSensorCheckService::notFound);
		var linked = stations.findLinkedBarem(sensor.sensorExternalId());
		Instant checkedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
		boolean reading = sensor.online() && sensor.heightCm() != null;
		BigDecimal volume = null;
		String messageCode;
		if (!sensor.online()) {
			messageCode = "sensorNotReachable";
		} else if (sensor.heightCm() == null) {
			messageCode = "sensorReadingMissing";
		} else if (baremFileId == null && linked.isEmpty()) {
			messageCode = "volumeSensorUnlinked";
		} else {
			String points = baremFileId != null ? documents.findMetadata(baremFileId)
				.filter(document -> FuelDocumentRepository.BAREM.equals(document.kind()))
				.map(document -> document.pointsJson()).orElse(null) : linked.get().pointsJson();
			if (points == null) {
				messageCode = "volumeBaremMissing";
			} else {
				FuelBaremCurveModel curve = access.curve(points);
				messageCode = curve.points().size() < 2 ? "volumeBaremPointsInsufficient"
					: switch (curve.rangeOf(sensor.heightCm())) {
						case BELOW -> "volumeHeightBelowRange";
						case ABOVE -> "volumeHeightAboveRange";
						case WITHIN -> "sensorReachable";
					};
				if ("sensorReachable".equals(messageCode)) {
					volume = curve.volumeAt(sensor.heightCm(), "sensorExternalId");
				}
			}
		}
		long responseTime = Duration.ofNanos(System.nanoTime() - started).toMillis();
		return new FuelSensorCheckResponse(FuelSensorReadingResolver.VENDOR, sensor.sensorExternalId(), sensor.code(), sensor.name(),
			sensor.online(), sensor.online() ? "connected" : "disconnected", checkedAt,
			reading ? FuelSensorReadingResolver.measuredAt(checkedAt) : null, responseTime, reading ? sensor.heightCm() : null,
			volume, messageCode, message(messageCode), linked.isPresent());
	}

	static FuelStationException notFound() {
		return new FuelStationException(HttpStatus.NOT_FOUND, "IgasSensor.NotFound", "NotFound",
			"The iGAS sensor was not found.", Map.of());
	}

	private static String message(String code) {
		return switch (code) {
			case "sensorReachable" -> "Sensor is reachable.";
			case "sensorNotReachable" -> "Sensor is not reachable. Contact iGAS to check the sensor or API.";
			case "sensorReadingMissing" -> "Sensor is connected but has not reported a reading.";
			case "volumeSensorUnlinked" -> "Sensor is not linked to a tank, so the volume cannot be converted.";
			case "volumeBaremMissing" -> "The tank has no active barem, so the volume cannot be converted.";
			case "volumeHeightBelowRange" -> "The measured height is below the barem calibration range.";
			case "volumeHeightAboveRange" -> "The measured height is above the barem calibration range.";
			default -> "The barem does not have enough conversion points.";
		};
	}
}
