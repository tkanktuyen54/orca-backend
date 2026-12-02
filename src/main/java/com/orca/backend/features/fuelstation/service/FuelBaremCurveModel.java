package com.orca.backend.features.fuelstation.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

import com.orca.backend.features.fuelstation.dto.FuelBaremPointDto;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.PoInput;
import com.orca.backend.features.fuelstation.exception.FuelStationException;

/** Piecewise linear barem curve shared by the create, detail and decision slices. */
public record FuelBaremCurveModel(List<FuelBaremPointDto> points) {

	public static final String METHOD = "piecewiseLinearInterpolation";
	public static final int METHOD_VERSION = 1;
	public static final int SCALE = 6;

	public FuelBaremCurveModel {
		points = List.copyOf(points);
		if (points.isEmpty()) {
			throw new IllegalArgumentException("A barem curve needs points");
		}
	}

	public BigDecimal minHeightCm() {
		return points.getFirst().heightCm();
	}

	public BigDecimal maxHeightCm() {
		return points.getLast().heightCm();
	}

	public BigDecimal minVolumeLiters() {
		return points.getFirst().volumeLiters();
	}

	public BigDecimal maxVolumeLiters() {
		return points.getLast().volumeLiters();
	}

	/** Returns the interpolated liters or throws {@code FuelTankBarem.HeightBelowRange/HeightAboveRange}. */
	public BigDecimal volumeAt(BigDecimal heightCm, String field) {
		return switch (rangeOf(heightCm)) {
			case BELOW -> throw FuelStationException.validation(field, "FuelTankBarem.HeightBelowRange",
				"The measured height is below the barem calibration range.", rangeMetadata(heightCm));
			case ABOVE -> throw FuelStationException.validation(field, "FuelTankBarem.HeightAboveRange",
				"The measured height is above the barem calibration range.", rangeMetadata(heightCm));
			case WITHIN -> interpolate(heightCm);
		};
	}

	public Range rangeOf(BigDecimal heightCm) {
		if (heightCm.compareTo(minHeightCm()) < 0) {
			return Range.BELOW;
		}
		return heightCm.compareTo(maxHeightCm()) > 0 ? Range.ABOVE : Range.WITHIN;
	}

	private BigDecimal interpolate(BigDecimal heightCm) {
		for (int index = 1; index < points.size(); index++) {
			FuelBaremPointDto upper = points.get(index);
			if (heightCm.compareTo(upper.heightCm()) <= 0) {
				FuelBaremPointDto lower = points.get(index - 1);
				BigDecimal ratio = heightCm.subtract(lower.heightCm())
					.divide(upper.heightCm().subtract(lower.heightCm()), 12, RoundingMode.HALF_UP);
				return scale(lower.volumeLiters().add(upper.volumeLiters().subtract(lower.volumeLiters()).multiply(ratio)));
			}
		}
		return scale(points.getFirst().volumeLiters());
	}

	private Map<String, Object> rangeMetadata(BigDecimal heightCm) {
		return Map.of("heightCm", heightCm, "minHeightCm", minHeightCm(), "maxHeightCm", maxHeightCm());
	}

	/** Average daily dispensing × supplier lead time days + minimum stock, or {@code null} while an input is missing. */
	public static BigDecimal poTriggerLiters(PoInput config) {
		if (config == null || config.averageDailyDispensingLiters() == null || config.supplierLeadTimeDays() == null
			|| config.minimumStockLiters() == null) {
			return null;
		}
		return scale(config.averageDailyDispensingLiters().multiply(BigDecimal.valueOf(config.supplierLeadTimeDays()))
			.add(config.minimumStockLiters()));
	}

	public static BigDecimal scale(BigDecimal value) {
		BigDecimal stripped = value.setScale(SCALE, RoundingMode.HALF_UP).stripTrailingZeros();
		return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
	}

	public enum Range {
		BELOW, WITHIN, ABOVE
	}
}
