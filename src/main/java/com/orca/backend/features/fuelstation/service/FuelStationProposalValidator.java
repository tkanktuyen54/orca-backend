package com.orca.backend.features.fuelstation.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.Address;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.Location;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.PoInput;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.SensorInput;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.TankInput;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.ThresholdInput;
import com.orca.backend.features.fuelstation.dto.response.FuelStationErrorResponse.FieldError;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestState;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;
import com.orca.backend.features.fuelstation.service.FuelStationLookupService.Sensor;

/** Normalizes draft proposals and enforces the UC12.04.03 submit rules. */
@Component
class FuelStationProposalValidator {

	static final int NAME_MAX = 40;
	static final int ADDRESS_MAX = 500;
	static final int TEXT_MAX = 1000;
	static final String DEFAULT_TANK_NAME = "Bể 1";
	static final String ADDED = "added";
	static final String LITERS = "liters";
	static final String HEIGHT = "height";
	private static final BigDecimal MAXIMUM_AMOUNT = new BigDecimal("999999999999");
	private static final String CODE = "InternalFuelStationRequest.";
	private static final String TANK = "tanks[0]";

	private final FuelDocumentAccessService documents;
	private final FuelStationRepository stations;

	FuelStationProposalValidator(FuelDocumentAccessService documents, FuelStationRepository stations) {
		this.documents = documents;
		this.stations = stations;
	}

	/** Draft rules: storage limits, valid references and enums, without required fields. */
	FuelStationProposalDto draft(Actor actor, FuelStationProposalDto input, RequestState existing, Instant now) {
		FuelStationProposalDto proposal = normalize(input == null ? empty() : input);
		var issues = new Issues();
		maxLength(issues, "name", proposal.name(), NAME_MAX, "NameTooLong");
		maxLength(issues, "location.address.fullAddress", proposal.address(), ADDRESS_MAX, "AddressTooLong");
		maxLength(issues, "note", proposal.note(), TEXT_MAX, "NoteTooLong");
		maxLength(issues, "reason", proposal.reason(), TEXT_MAX, "ReasonTooLong");
		if (proposal.representativeEmployeeId() != null
			&& FuelStationLookupService.representative(proposal.representativeEmployeeId()).isEmpty()) {
			issues.add("representativeEmployeeId", CODE + "RepresentativeNotFound", "The representative was not found.");
		}
		if (proposal.tanks() != null && proposal.tanks().size() > 1) {
			issues.add("tanks", CODE + "TankCountUnsupported", "Only one tank is supported.", Map.of("maximumCount", 1));
		}
		TankInput tank = proposal.tank();
		if (tank != null) {
			if (!ADDED.equals(tank.operation()) || tank.tankId() != null) {
				issues.add(TANK + ".operation", CODE + "TankOperationInvalid", "A new station can only add a tank.");
			}
			maxLength(issues, TANK + ".name", tank.name(), NAME_MAX, "TankNameTooLong");
			SensorInput sensor = tank.sensor();
			if (sensor != null && sensor.vendor() != null && !FuelSensorReadingResolver.VENDOR.equals(sensor.vendor())) {
				issues.add(TANK + ".sensor.vendor", "IgasSensor.VendorInvalid", "The sensor vendor is invalid.");
			}
			ThresholdInput threshold = tank.minimumPumpThreshold();
			if (threshold != null && threshold.mode() != null && !LITERS.equals(threshold.mode())
				&& !HEIGHT.equals(threshold.mode())) {
				issues.add(TANK + ".minimumPumpThreshold.mode", CODE + "ThresholdModeInvalid",
					"The threshold mode must be liters or height.");
			}
		}
		issues.throwIfAny();
		if (proposal.imageFileId() != null && !Objects.equals(proposal.imageFileId(), existing == null ? null : existing.imageFileId())) {
			documents.requireOwned(actor, proposal.imageFileId(), FuelDocumentRepository.IMAGE, "imageFileId", now);
		}
		Long barem = proposal.baremFileId();
		if (barem != null && !Objects.equals(barem, existing == null ? null : existing.baremFileId())) {
			documents.requireOwned(actor, barem, FuelDocumentRepository.BAREM, TANK + ".baremFileId", now);
		}
		return withThresholdLiters(proposal, false);
	}

	/** Submit rules for a proposal already accepted by {@link #draft}. */
	Submission submit(FuelStationProposalDto proposal, Instant now) {
		var issues = new Issues();
		required(issues, "name", proposal.name(), "NameRequired", "The station name is required.");
		required(issues, "location.address.fullAddress", proposal.address(), "AddressRequired", "The address is required.");
		required(issues, "representativeEmployeeId", proposal.representativeEmployeeId(), "RepresentativeRequired",
			"The representative is required.");
		TankInput tank = proposal.tank();
		PoInput po = proposal.poTriggerConfig();
		if (tank == null) {
			issues.add("tanks", CODE + "TankRequired", "A tank is required.");
		} else {
			SensorInput sensor = tank.sensor();
			if (sensor == null || sensor.externalSensorKey() == null) {
				issues.add(TANK + ".sensor.externalSensorKey", "IgasSensor.SensorExternalIdRequired",
					"The iGAS sensor is required.");
			} else if (sensor.vendor() == null) {
				issues.add(TANK + ".sensor.vendor", "IgasSensor.VendorInvalid", "The sensor vendor is invalid.");
			}
			required(issues, TANK + ".baremFileId", tank.baremFileId(), "BaremUploadFileRequired",
				"A barem file is required.");
			if (tank.capacityLiters() == null) {
				issues.add(TANK + ".capacityLiters", CODE + "CapacityRequired", "The maximum capacity is required.");
			} else if (tank.capacityLiters().signum() <= 0) {
				issues.add(TANK + ".capacityLiters", CODE + "CapacityMustBePositive", "The maximum capacity must be positive.");
			} else {
				amount(issues, TANK + ".capacityLiters", tank.capacityLiters());
			}
			ThresholdInput threshold = tank.minimumPumpThreshold();
			String thresholdField = TANK + ".minimumPumpThreshold";
			if (threshold == null || threshold.mode() == null) {
				issues.add(thresholdField, CODE + "MinimumPumpThresholdRequired", "The minimum pump threshold is required.");
			} else if (HEIGHT.equals(threshold.mode())) {
				nonnegative(issues, thresholdField + ".heightCm", threshold.heightCm(), "MinimumPumpThresholdRequired");
			} else {
				nonnegative(issues, thresholdField + ".liters", threshold.liters(), "MinimumPumpThresholdRequired");
			}
		}
		if (po == null) {
			issues.add("poTriggerConfig", CODE + "PoTriggerConfigRequired", "The PO trigger configuration is required.");
		} else {
			nonnegative(issues, "poTriggerConfig.averageDailyDispensingLiters", po.averageDailyDispensingLiters(),
				"AverageDailyDispensingRequired");
			nonnegative(issues, "poTriggerConfig.supplierLeadTimeDays",
				po.supplierLeadTimeDays() == null ? null : BigDecimal.valueOf(po.supplierLeadTimeDays()), "SupplierLeadTimeRequired");
			nonnegative(issues, "poTriggerConfig.minimumStockLiters", po.minimumStockLiters(), "MinimumStockRequired");
		}
		issues.throwIfAny();

		String sensorField = TANK + ".sensor.externalSensorKey";
		Sensor sensor = FuelSensorReadingResolver.require(tank.sensor().vendor(), tank.sensor().externalSensorKey(),
			TANK + ".sensor.vendor", sensorField);
		var reading = FuelSensorReadingResolver.requireReading(sensor, sensorField, now);
		if (stations.isSensorLinked(sensor.sensorExternalId())) {
			throw sensorAlreadyLinked();
		}
		FuelBaremCurveModel curve = documents.curve(documents.barem(tank.baremFileId()));
		BigDecimal current = curve.volumeAt(reading.currentHeightCm(), sensorField);
		FuelStationProposalDto resolved = withThresholdLiters(proposal, true, curve);
		BigDecimal threshold = resolved.tank().minimumPumpThreshold().liters();
		BigDecimal capacity = tank.capacityLiters();
		if (current.compareTo(capacity) > 0) {
			issues.add(TANK + ".currentVolumeLiters", CODE + "CurrentVolumeExceedsCapacity",
				"The current volume cannot exceed the maximum capacity.", Map.of("currentVolumeLiters", current));
		}
		if (threshold.compareTo(capacity) >= 0) {
			issues.add(TANK + ".minimumPumpThreshold", CODE + "MinimumPumpThresholdNotBelowCapacity",
				"The minimum pump threshold must be below the maximum capacity.", Map.of("liters", threshold));
		}
		issues.throwIfAny();
		BigDecimal trigger = FuelBaremCurveModel.poTriggerLiters(po);
		return new Submission(resolved, sensor.sensorExternalId(), capacity, current, threshold, trigger);
	}

	private FuelStationProposalDto withThresholdLiters(FuelStationProposalDto proposal, boolean strict) {
		TankInput tank = proposal.tank();
		ThresholdInput threshold = tank == null ? null : tank.minimumPumpThreshold();
		if (threshold == null || !HEIGHT.equals(threshold.mode()) || threshold.heightCm() == null || tank.baremFileId() == null) {
			return proposal;
		}
		try {
			return withThresholdLiters(proposal, strict, documents.curve(documents.barem(tank.baremFileId())));
		} catch (FuelStationException unavailable) {
			return proposal;
		}
	}

	private static FuelStationProposalDto withThresholdLiters(FuelStationProposalDto proposal, boolean strict, FuelBaremCurveModel curve) {
		TankInput tank = proposal.tank();
		ThresholdInput threshold = tank.minimumPumpThreshold();
		if (!HEIGHT.equals(threshold.mode())) {
			return proposal;
		}
		String field = TANK + ".minimumPumpThreshold.heightCm";
		BigDecimal liters;
		if (strict) {
			liters = curve.volumeAt(threshold.heightCm(), field);
		} else if (curve.rangeOf(threshold.heightCm()) == FuelBaremCurveModel.Range.WITHIN) {
			liters = curve.volumeAt(threshold.heightCm(), field);
		} else {
			liters = null;
		}
		var resolved = new ThresholdInput(HEIGHT, liters, threshold.heightCm());
		return withTank(proposal, new TankInput(tank.operation(), tank.tankId(), tank.name(), tank.capacityLiters(),
			tank.sensor(), tank.baremFileId(), resolved));
	}

	private static FuelStationProposalDto normalize(FuelStationProposalDto input) {
		Location location = input.location();
		Address address = location == null || location.address() == null ? null : location.address();
		Location normalizedLocation = address == null ? null
			: new Location(new Address(text(address.addressLine1()), text(address.fullAddress())));
		List<TankInput> tanks = input.tanks() == null ? null : input.tanks().stream().map(tank -> tank == null ? null
			: new TankInput(tank.operation() == null ? ADDED : tank.operation().strip(), tank.tankId(),
				tank.name() == null || tank.name().isBlank() ? DEFAULT_TANK_NAME : tank.name().strip(), tank.capacityLiters(),
				sensor(tank.sensor()), tank.baremFileId(), threshold(tank.minimumPumpThreshold())))
			.toList();
		if (tanks != null && tanks.contains(null)) {
			throw FuelStationException.invalidParameter("tanks", "A tank entry is empty.");
		}
		return new FuelStationProposalDto(text(input.name()), normalizedLocation, input.representativeEmployeeId(), input.imageFileId(),
			text(input.note()), input.poTriggerConfig(), tanks == null || tanks.isEmpty() ? null : tanks, text(input.reason()));
	}

	private static SensorInput sensor(SensorInput sensor) {
		if (sensor == null || (text(sensor.vendor()) == null && text(sensor.externalSensorKey()) == null)) {
			return null;
		}
		String vendor = text(sensor.vendor());
		return new SensorInput(vendor == null ? null : vendor.toLowerCase(Locale.ROOT), text(sensor.externalSensorKey()));
	}

	private static ThresholdInput threshold(ThresholdInput threshold) {
		if (threshold == null) {
			return null;
		}
		String mode = text(threshold.mode());
		if (mode == null) {
			mode = threshold.liters() != null ? LITERS : threshold.heightCm() != null ? HEIGHT : null;
		}
		return new ThresholdInput(mode, HEIGHT.equals(mode) ? null : threshold.liters(),
			LITERS.equals(mode) ? null : threshold.heightCm());
	}

	private static FuelStationProposalDto withTank(FuelStationProposalDto proposal, TankInput tank) {
		return new FuelStationProposalDto(proposal.name(), proposal.location(), proposal.representativeEmployeeId(), proposal.imageFileId(),
			proposal.note(), proposal.poTriggerConfig(), List.of(tank), proposal.reason());
	}

	private static FuelStationProposalDto empty() {
		return new FuelStationProposalDto(null, null, null, null, null, null, null, null);
	}

	private static String text(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	private static void maxLength(Issues issues, String field, String value, int maximum, String code) {
		if (value != null && value.codePointCount(0, value.length()) > maximum) {
			issues.add(field, CODE + code, "The value exceeds " + maximum + " characters.", Map.of("maxLength", maximum));
		}
	}

	private static void required(Issues issues, String field, Object value, String code, String message) {
		if (value == null) {
			issues.add(field, CODE + code, message);
		}
	}

	private static void nonnegative(Issues issues, String field, BigDecimal value, String requiredCode) {
		if (value == null) {
			issues.add(field, CODE + requiredCode, "The value is required.");
		} else if (value.signum() < 0) {
			issues.add(field, CODE + "ValueNegative", "The value cannot be negative.", Map.of("value", value));
		} else {
			amount(issues, field, value);
		}
	}

	private static void amount(Issues issues, String field, BigDecimal value) {
		if (value.compareTo(MAXIMUM_AMOUNT) > 0 || value.stripTrailingZeros().scale() > FuelBaremCurveModel.SCALE) {
			issues.add(field, CODE + "ValueOutOfRange", "The value is out of range.", Map.of("value", value));
		}
	}

	static FuelStationException sensorAlreadyLinked() {
		return new FuelStationException(HttpStatus.CONFLICT, CODE + "SensorAlreadyLinked", "Conflict",
			"The sensor is already linked to an internal fuel station.", Map.of());
	}

	record Submission(FuelStationProposalDto proposal, String sensorExternalId, BigDecimal capacityLiters,
		BigDecimal currentVolumeLiters, BigDecimal minimumPumpThresholdLiters, BigDecimal poTriggerLiters) {
	}

	private static final class Issues {
		private final Map<String, List<FieldError>> fields = new LinkedHashMap<>();
		private final List<FieldError> all = new ArrayList<>();

		void add(String field, String code, String message) {
			add(field, code, message, Map.of());
		}

		void add(String field, String code, String message, Map<String, ?> metadata) {
			var error = new FieldError(code, message, metadata);
			fields.computeIfAbsent(field, _ -> new ArrayList<>()).add(error);
			all.add(error);
		}

		void throwIfAny() {
			if (all.isEmpty()) {
				return;
			}
			boolean single = all.stream().map(FieldError::code).distinct().count() == 1;
			Map<String, List<FieldError>> copy = new LinkedHashMap<>();
			fields.forEach((field, errors) -> copy.put(field, List.copyOf(errors)));
			throw new FuelStationException(HttpStatus.BAD_REQUEST, single ? all.getFirst().code() : "Validation.Failed",
				"Validation", single ? all.getFirst().message() : "Some fields are invalid.", copy);
		}
	}
}
