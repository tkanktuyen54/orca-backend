package com.orca.backend.features.fuelstation.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.orca.backend.features.fuelstation.dto.FuelBaremPointDto;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.ThresholdInput;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository.DocumentMetadata;
import com.orca.backend.features.fuelstation.service.FuelStationLookupService.Sensor;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Derived liters for detail profiles and the approval snapshot. */
@Component
public class FuelVolumeCalculator {

	private static final TypeReference<List<FuelBaremPointDto>> POINTS = new TypeReference<>() {
	};

	private final FuelDocumentRepository documents;
	private final JsonMapper json;

	FuelVolumeCalculator(FuelDocumentRepository documents, JsonMapper json) {
		this.documents = documents;
		this.json = json;
	}

	public Barem barem(Long baremFileId) {
		DocumentMetadata metadata = baremFileId == null ? null : documents.findMetadata(baremFileId)
			.filter(document -> FuelDocumentRepository.BAREM.equals(document.kind())).orElse(null);
		if (metadata == null) {
			return null;
		}
		List<FuelBaremPointDto> points = metadata.pointsJson() == null ? List.of() : json.readValue(metadata.pointsJson(), POINTS);
		return new Barem(metadata, points.isEmpty() ? null : new FuelBaremCurveModel(points));
	}

	/** Liters at the current local sensor height, or {@code null} without an online reading inside the curve. */
	public static BigDecimal currentLiters(String sensorKey, Barem barem) {
		BigDecimal height = sensorKey == null ? null
			: FuelStationLookupService.sensor(sensorKey).filter(Sensor::online).map(Sensor::heightCm).orElse(null);
		return litersAt(barem, height, "currentVolumeLiters");
	}

	/** Stored liters win; height mode falls back to the curve when liters were not resolved yet. */
	public static BigDecimal thresholdLiters(ThresholdInput threshold, Barem barem) {
		if (threshold == null) {
			return null;
		}
		if (threshold.liters() != null) {
			return FuelBaremCurveModel.scale(threshold.liters());
		}
		return "height".equals(threshold.mode()) ? litersAt(barem, threshold.heightCm(), "minimumPumpThreshold") : null;
	}

	private static BigDecimal litersAt(Barem barem, BigDecimal height, String field) {
		if (barem == null || barem.curve() == null || height == null
			|| barem.curve().rangeOf(height) != FuelBaremCurveModel.Range.WITHIN) {
			return null;
		}
		return barem.curve().volumeAt(height, field);
	}

	public record Barem(DocumentMetadata metadata, FuelBaremCurveModel curve) {
		public Barem {
			Objects.requireNonNull(metadata);
		}
	}
}
