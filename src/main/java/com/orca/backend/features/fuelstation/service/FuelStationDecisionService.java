package com.orca.backend.features.fuelstation.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.fuelstation.dto.request.FuelStationDecisionRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelStationMutationResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationMutationResponse.Workflow;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestRecord;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestState;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;

/** Single-row request transitions; bulk decisions call these methods through the Spring proxy, one transaction per row. */
@Service
public class FuelStationDecisionService {

	public static final String APPROVE = "approve";
	public static final String REJECT = "reject";
	public static final String REVOKE = "revoke";
	static final int REASON_LIMIT = 1000;

	private final FuelStationRequestRepository requests;
	private final FuelStationRepository stations;
	private final FuelStationSnapshotFactory freezer;

	FuelStationDecisionService(FuelStationRequestRepository requests, FuelStationRepository stations, FuelStationSnapshotFactory freezer) {
		this.requests = requests;
		this.stations = stations;
		this.freezer = freezer;
	}

	@Transactional
	public FuelStationMutationResponse approve(Actor actor, long id, FuelStationDecisionRequest decision) {
		String reason = reason(decision, false, "InternalFuelStationRequest.ReasonTooLong");
		RequestRecord request = lockPending(actor, id, decision, APPROVE);
		Instant now = now();
		var snapshot = freezer.freeze(request, stations.nextCode());
		if (stations.isSensorLinked(snapshot.sensorExternalId())) {
			throw sensorAlreadyLinked();
		}
		long stationId;
		try {
			stationId = stations.insert(snapshot, now);
		} catch (DuplicateKeyException error) {
			throw sensorAlreadyLinked();
		}
		return transition(actor, request, FuelRequestPolicy.CONFIRMED, APPROVE, reason, stationId, now);
	}

	@Transactional
	public FuelStationMutationResponse reject(Actor actor, long id, FuelStationDecisionRequest decision) {
		String reason = reason(decision, true, "InternalFuelStationRequest.ReasonTooLong");
		RequestRecord request = lockPending(actor, id, decision, REJECT);
		return transition(actor, request, FuelRequestPolicy.REJECTED, REJECT, reason, null, now());
	}

	@Transactional
	public FuelStationMutationResponse revoke(Actor actor, long id, FuelStationDecisionRequest decision) {
		String reason = reason(decision, false, "InternalFuelStationRequest.RevocationReasonTooLong");
		RequestRecord request = lockPending(actor, id, decision, REVOKE);
		return transition(actor, request, FuelRequestPolicy.REVOKED, REVOKE, reason, null, now());
	}

	/** Validates the decision input without touching storage, so bulk can reject a bad batch before any row. */
	public static String reason(FuelStationDecisionRequest decision, boolean required, String tooLongCode) {
		String reason = decision == null || decision.reason() == null || decision.reason().isBlank()
			? null : decision.reason().strip();
		if (required && reason == null) {
			throw FuelStationException.validation("reason", "InternalFuelStationRequest.ReasonRequired",
				"A rejection reason is required.", Map.of());
		}
		if (reason != null && reason.length() > REASON_LIMIT) {
			throw FuelStationException.validation("reason", tooLongCode, "The reason cannot exceed 1000 characters.",
				Map.of("maxLength", REASON_LIMIT));
		}
		if (decision != null && decision.version() != null && decision.version() < 1) {
			throw FuelStationException.validation("version", "InternalFuelStationRequest.VersionInvalid",
				"A positive aggregate version is required.", Map.of());
		}
		return reason;
	}

	private RequestRecord lockPending(Actor actor, long id, FuelStationDecisionRequest decision, String action) {
		RequestRecord request = requests.lockById(id).orElseThrow(FuelStationDecisionService::notFound);
		FuelRequestPolicy.requireVisible(actor, request.ownerId(), request.state().status());
		if (REVOKE.equals(action)) {
			actor.requireCreate();
			actor.requireOwner(request.ownerId());
		} else {
			actor.requireApprove();
		}
		if (decision != null && decision.version() != null && decision.version() != request.state().version()) {
			throw FuelStationException.conflict("InternalFuelStationRequest.VersionConflict",
				"The request was changed by another user. Reload it and try again.");
		}
		if (!FuelRequestPolicy.PENDING_APPROVAL.equals(request.state().status())) {
			throw FuelStationException.conflict("InternalFuelStationRequest.InvalidTransition",
				"The request is no longer pending approval.");
		}
		return request;
	}

	private FuelStationMutationResponse transition(Actor actor, RequestRecord request, String status, String action, String reason,
		Long stationId, Instant now) {
		RequestState current = request.state();
		int version = current.version() + 1;
		var next = new RequestState(status, version, current.name(), current.proposalJson(), current.imageFileId(),
			current.baremFileId(), current.latestRevisionId(), current.latestRevisionHash(),
			stationId == null ? current.officialStationId() : stationId, reason);
		if (!requests.update(request.id(), current.version(), next, now)) {
			throw FuelStationException.conflict("InternalFuelStationRequest.VersionConflict",
				"The request was changed by another user. Reload it and try again.");
		}
		requests.appendActivity(request.id(), actor.key(), action, status, reason, now);
		return new FuelStationMutationResponse(request.id(), version, FuelRequestPolicy.draftRevisionId(status, version), null,
			new Workflow(status, FuelRequestPolicy.availableActions(actor, request.ownerId(), status)), next.officialStationId());
	}

	static FuelStationException notFound() {
		return FuelStationException.notFound("InternalFuelStationRequest.NotFound", "The fuel station request was not found.");
	}

	private static FuelStationException sensorAlreadyLinked() {
		return FuelStationException.conflict("InternalFuelStationRequest.SensorAlreadyLinked",
			"The sensor is already linked to another fuel station.");
	}

	private static Instant now() {
		return Instant.now().truncatedTo(ChronoUnit.MICROS);
	}
}
