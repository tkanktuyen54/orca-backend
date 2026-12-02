package com.orca.backend.features.fuelstation.service;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.TankInput;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository.StationSnapshot;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestRecord;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.SubmittedRevision;

import tools.jackson.databind.json.JsonMapper;

/** Builds the frozen official station from the latest submitted revision of a pending request. */
@Component
class FuelStationSnapshotFactory {

	private final FuelStationRequestRepository requests;
	private final FuelVolumeCalculator figures;
	private final JsonMapper json;

	FuelStationSnapshotFactory(FuelStationRequestRepository requests, FuelVolumeCalculator figures, JsonMapper json) {
		this.requests = requests;
		this.figures = figures;
		this.json = json;
	}

	StationSnapshot freeze(RequestRecord request, String code) {
		Long revisionId = request.state().latestRevisionId();
		String proposalJson = revisionId == null ? null
			: requests.findRevision(request.id(), revisionId).map(SubmittedRevision::proposalJson).orElse(null);
		if (proposalJson == null) {
			throw FuelStationException.conflict("InternalFuelStationRequest.NoRevisionToApply",
				"The request has no submitted revision to approve.");
		}
		FuelStationProposalDto proposal = json.readValue(proposalJson, FuelStationProposalDto.class);
		TankInput tank = proposal.tank();
		String sensorKey = tank == null || tank.sensor() == null ? null : tank.sensor().externalSensorKey();
		var barem = figures.barem(proposal.baremFileId());
		BigDecimal threshold = tank == null ? null : FuelVolumeCalculator.thresholdLiters(tank.minimumPumpThreshold(), barem);
		BigDecimal poTrigger = FuelBaremCurveModel.poTriggerLiters(proposal.poTriggerConfig());
		if (Stream.of(proposal.name(), proposal.address(), proposal.representativeEmployeeId(), sensorKey,
			tank == null ? null : tank.capacityLiters(), threshold, poTrigger).anyMatch(Objects::isNull)) {
			throw FuelStationException.conflict("InternalFuelStationRequest.InvalidTransition",
				"The submitted revision is incomplete and cannot be approved.");
		}
		// The official column is required; an unavailable reading at approval time freezes zero liters.
		BigDecimal current = Objects.requireNonNullElse(FuelVolumeCalculator.currentLiters(sensorKey, barem), BigDecimal.ZERO);
		return new StationSnapshot(request.id(), code, FuelStationRepository.INACTIVE, proposal.name(),
			proposal.address(), proposal.representativeEmployeeId(), proposal.imageFileId(), sensorKey,
			FuelBaremCurveModel.scale(tank.capacityLiters()), current, threshold, poTrigger, proposalJson);
	}
}
