package com.orca.backend.features.fuelstation.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.fuelstation.FuelStationApiContract;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.Address;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.Location;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.PoInput;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.TankInput;
import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto.ThresholdInput;
import com.orca.backend.features.fuelstation.dto.response.FuelStationActivityResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationDetailResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationProfileResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationProfileResponse.BaremSummary;
import com.orca.backend.features.fuelstation.dto.response.FuelStationProfileResponse.PoTriggerView;
import com.orca.backend.features.fuelstation.dto.response.FuelStationProfileResponse.SensorView;
import com.orca.backend.features.fuelstation.dto.response.FuelStationProfileResponse.TankView;
import com.orca.backend.features.fuelstation.dto.response.FuelStationProfileResponse.ThresholdView;
import com.orca.backend.features.fuelstation.dto.response.FuelStationRequestDetailResponse;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository.StationRecord;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestRecord;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;
import com.orca.backend.features.fuelstation.service.FuelVolumeCalculator.Barem;

import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly = true)
public class FuelStationDetailService {

	private static final String VENDOR = "igas";

	private final FuelStationRequestRepository requests;
	private final FuelStationRepository stations;
	private final FuelVolumeCalculator figures;
	private final FuelSensorCheckService sensorChecks;
	private final JsonMapper json;

	FuelStationDetailService(FuelStationRequestRepository requests, FuelStationRepository stations, FuelVolumeCalculator figures,
		FuelSensorCheckService sensorChecks, JsonMapper json) {
		this.sensorChecks = sensorChecks;
		this.requests = requests;
		this.stations = stations;
		this.figures = figures;
		this.json = json;
	}

	public FuelStationDetailResponse station(Actor actor, long id) {
		actor.requireView();
		StationRecord station = stations.findById(id).orElseThrow(() -> FuelStationException.notFound(
			"InternalFuelStation.NotFound", "The internal fuel station was not found."));
		var snapshot = station.snapshot();
		FuelStationProposalDto frozen = proposal(snapshot.proposalJson());
		// Stored columns are authoritative for the frozen official fields; the proposal supplies the rest.
		var stored = new FuelStationProposalDto(snapshot.name(), mergeAddress(frozen.location(), snapshot.address()),
			snapshot.representativeId(), snapshot.imageFileId(), frozen.note(), frozen.poTriggerConfig(), frozen.tanks(),
			frozen.reason());
		ThresholdInput frozenThreshold = frozen.tank() == null ? null : frozen.tank().minimumPumpThreshold();
		var official = new Official(station.id(), snapshot.code(), snapshot.capacityLiters(), snapshot.currentFuelLiters(),
			new ThresholdInput(frozenThreshold == null ? "liters" : frozenThreshold.mode(),
				snapshot.minimumPumpThresholdLiters(), frozenThreshold == null ? null : frozenThreshold.heightCm()),
			snapshot.poTriggerLiters());
		return new FuelStationDetailResponse(station.id(), station.id(), snapshot.code(), snapshot.status(), snapshot.sourceRequestId(),
			profile(stored, official), station.createdAt(), station.updatedAt());
	}

	public FuelStationRequestDetailResponse request(Actor actor, long id) {
		return requestDetail(actor, visible(actor, id));
	}

	public FuelStationRequestDetailResponse draft(Actor actor, long id) {
		RequestRecord request = visible(actor, id);
		actor.requireCreate();
		actor.requireOwner(request.ownerId());
		if (!FuelRequestPolicy.editable(request.state().status())) {
			throw FuelStationException.conflict("InternalFuelStationRequest.InvalidTransition",
				"Only draft, rejected or revoked requests can be edited.");
		}
		return requestDetail(actor, request);
	}

	public List<FuelStationActivityResponse> activityHistory(Actor actor, long id) {
		visible(actor, id);
		return requests.findActivities(id).stream().map(activity -> {
			var person = FuelStationActorResolver.findActor(activity.actorId());
			return new FuelStationActivityResponse(activity.action(), activity.status(), person.map(Actor::id).orElse(null),
				person.map(Actor::name).orElse(activity.actorId()), activity.reason(), activity.occurredAt());
		}).toList();
	}

	private RequestRecord visible(Actor actor, long id) {
		actor.requireRequests();
		RequestRecord request = requests.findById(id).orElseThrow(() -> FuelStationException.notFound(
			"InternalFuelStationRequest.NotFound", "The fuel station request was not found."));
		FuelRequestPolicy.requireVisible(actor, request.ownerId(), request.state().status());
		return request;
	}

	private FuelStationRequestDetailResponse requestDetail(Actor actor, RequestRecord request) {
		var state = request.state();
		Actor owner = FuelStationActorResolver.findActor(request.ownerId())
			.orElseThrow(() -> new IllegalStateException("Unknown fuel request owner"));
		boolean confirmed = FuelRequestPolicy.CONFIRMED.equals(state.status()) && state.officialStationId() != null;
		String officialCode = confirmed ? stations.findById(state.officialStationId())
			.map(station -> station.snapshot().code()).orElse(null) : null;
		return new FuelStationRequestDetailResponse(request.id(), request.id(), FuelRequestPolicy.requestCode(request.id()), officialCode,
			state.status(), state.status(), state.version(), FuelRequestPolicy.draftRevisionId(state.status(), state.version()),
			state.latestRevisionId(), state.latestRevisionHash(), state.officialStationId(),
			confirmed ? state.officialStationId() : null, state.reason(), owner.id(), owner.name(), request.createdAt(),
			request.updatedAt(), FuelRequestPolicy.availableActions(actor, request.ownerId(), state.status()),
			FuelStationApiContract.requestDetailUrl(request.id()), profile(proposal(state.proposalJson()), null));
	}

	private FuelStationProfileResponse profile(FuelStationProposalDto proposal, Official official) {
		TankInput tank = proposal.tank();
		Barem barem = figures.barem(proposal.baremFileId());
		TankView tankView = tank == null ? null : tank(tank, proposal.baremFileId(), barem, official);
		BigDecimal capacity = official != null ? official.capacityLiters()
			: tankView == null ? null : tankView.capacityLiters();
		var representative = proposal.representativeEmployeeId() == null ? null
			: FuelStationLookupService.representative(proposal.representativeEmployeeId()).orElse(null);
		return new FuelStationProfileResponse(proposal.name(), proposal.location(), representative, proposal.note(), proposal.imageFileId(),
			FuelStationApiContract.documentUrl(proposal.imageFileId()),
			poTrigger(proposal.poTriggerConfig(), official == null ? null : official.poTriggerLiters()), capacity,
			tankView == null ? null : tankView.currentVolumeLiters(), tankView == null ? List.of() : List.of(tankView));
	}

	private TankView tank(TankInput tank, Long baremFileId, Barem barem, Official official) {
		String sensorKey = tank.sensor() == null ? null : tank.sensor().externalSensorKey();
		BigDecimal current = FuelVolumeCalculator.currentLiters(sensorKey, barem);
		if (current == null && official != null) {
			current = official.currentLiters();
		}
		ThresholdInput threshold = official != null ? official.threshold() : tank.minimumPumpThreshold();
		var thresholdView = threshold == null ? null : new ThresholdView(threshold.mode(),
			FuelVolumeCalculator.thresholdLiters(threshold, barem), threshold.heightCm());
		return new TankView(official == null ? tank.tankId() : Long.valueOf(official.id()), official == null ? null : official.code(),
			tank.name(), official == null ? scale(tank.capacityLiters()) : official.capacityLiters(), current,
			!"removed".equals(tank.operation()), sensor(sensorKey, official == null ? baremFileId : null), summary(barem),
			thresholdView);
	}

	// Callers enforce visibility. Requests pass their own barem; official stations pass null for the linked barem.
	// Unknown keys keep the bare key; checking first avoids a rollback-only failure in this transaction.
	private SensorView sensor(String sensorKey, Long baremFileId) {
		if (sensorKey == null) {
			return null;
		}
		if (FuelStationLookupService.sensor(sensorKey.strip()).isEmpty()) {
			return new SensorView(VENDOR, sensorKey, null);
		}
		return new SensorView(null, sensorKey, sensorChecks.check(sensorKey, baremFileId));
	}

	private static BaremSummary summary(Barem barem) {
		if (barem == null) {
			return null;
		}
		FuelBaremCurveModel curve = barem.curve();
		return new BaremSummary(barem.metadata().id(), barem.metadata().originalName(),
			curve == null ? 0 : curve.points().size(), curve == null ? null : curve.minHeightCm(),
			curve == null ? null : curve.maxHeightCm(), curve == null ? null : curve.minVolumeLiters(),
			curve == null ? null : curve.maxVolumeLiters());
	}

	private static PoTriggerView poTrigger(PoInput config, BigDecimal frozenTrigger) {
		if (config == null) {
			return null;
		}
		return new PoTriggerView(config.averageDailyDispensingLiters(), config.supplierLeadTimeDays(),
			config.minimumStockLiters(), frozenTrigger != null ? frozenTrigger : FuelBaremCurveModel.poTriggerLiters(config));
	}

	private static Location mergeAddress(Location location, String address) {
		String line = location == null || location.address() == null ? null : location.address().addressLine1();
		return new Location(new Address(line, address));
	}

	private FuelStationProposalDto proposal(String proposalJson) {
		if (proposalJson == null || proposalJson.isBlank()) {
			return empty();
		}
		return Objects.requireNonNullElseGet(json.readValue(proposalJson, FuelStationProposalDto.class), FuelStationDetailService::empty);
	}

	private static FuelStationProposalDto empty() {
		return new FuelStationProposalDto(null, null, null, null, null, null, null, null);
	}

	private static BigDecimal scale(BigDecimal value) {
		return value == null ? null : FuelBaremCurveModel.scale(value);
	}

	private record Official(long id, String code, BigDecimal capacityLiters, BigDecimal currentLiters,
		ThresholdInput threshold, BigDecimal poTriggerLiters) {
	}
}
