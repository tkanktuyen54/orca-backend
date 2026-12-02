package com.orca.backend.features.fuelstation.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto;
import com.orca.backend.features.fuelstation.dto.request.CreateFuelStationDraftRequest;
import com.orca.backend.features.fuelstation.dto.request.FuelStationDraftMutationRequest;
import com.orca.backend.features.fuelstation.dto.response.DeleteFuelStationRequestResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationMutationResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationMutationResponse.Workflow;
import com.orca.backend.features.fuelstation.dto.response.FuelStationRevisionResponse;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestRecord;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestState;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;

import tools.jackson.databind.json.JsonMapper;

@Service
public class FuelStationCreationRequestService {

	static final String CREATE = "create";
	static final String UPDATE = "update";
	static final String SUBMIT = "submit";
	private static final String CODE = "InternalFuelStationRequest.";

	private final FuelStationRequestRepository requests;
	private final FuelStationProposalValidator proposals;
	private final JsonMapper json;
	private final Clock clock = Clock.systemUTC();

	FuelStationCreationRequestService(FuelStationRequestRepository requests, FuelStationProposalValidator proposals,
		JsonMapper json) {
		this.requests = requests;
		this.proposals = proposals;
		this.json = json;
	}

	@Transactional
	public FuelStationMutationResponse createDraft(Actor actor, CreateFuelStationDraftRequest draft) {
		actor.requireCreate();
		Instant now = now();
		FuelStationProposalDto proposal = proposals.draft(actor, draft == null ? null : draft.changes(), null, now);
		var state = state(FuelRequestPolicy.DRAFT, 1, proposal, null, null, null);
		long id = requests.insert(actor.key(), state, now);
		requests.appendActivity(id, actor.key(), CREATE, state.status(), null, now);
		return mutation(actor, id, actor.key(), state, null);
	}

	@Transactional
	public FuelStationMutationResponse updateDraft(Actor actor, long id, FuelStationDraftMutationRequest change) {
		RequestRecord record = lockEditable(actor, id, change);
		Instant now = now();
		FuelStationProposalDto proposal = change.changes() == null ? stored(record)
			: proposals.draft(actor, change.changes(), record.state(), now);
		RequestState current = record.state();
		var state = state(FuelRequestPolicy.DRAFT, current.version() + 1, proposal, current.latestRevisionId(),
			current.latestRevisionHash(), current.reason());
		write(record, state, now);
		requests.appendActivity(id, actor.key(), UPDATE, state.status(), null, now);
		return mutation(actor, id, record.ownerId(), state, null);
	}

	@Transactional
	public FuelStationMutationResponse submitNew(Actor actor, FuelStationProposalDto input) {
		actor.requireCreate();
		Instant now = now();
		FuelStationProposalDto proposal = proposals.submit(proposals.draft(actor, input, null, now), now).proposal();
		var pending = state(FuelRequestPolicy.PENDING_APPROVAL, 1, proposal, null, null, proposal.reason());
		long id = requests.insert(actor.key(), pending, now);
		return submitted(actor, id, actor.key(), pending, proposal, now);
	}

	@Transactional
	public FuelStationMutationResponse submitExisting(Actor actor, long id, FuelStationDraftMutationRequest change) {
		RequestRecord record = lockEditable(actor, id, change);
		Instant now = now();
		FuelStationProposalDto draft = change.changes() == null ? stored(record)
			: proposals.draft(actor, change.changes(), record.state(), now);
		FuelStationProposalDto proposal = proposals.submit(draft, now).proposal();
		var pending = state(FuelRequestPolicy.PENDING_APPROVAL, record.state().version() + 1, proposal,
			record.state().latestRevisionId(), record.state().latestRevisionHash(), proposal.reason());
		write(record, pending, now);
		return submitted(actor, id, record.ownerId(), pending, proposal, now);
	}

	@Transactional
	public DeleteFuelStationRequestResponse delete(Actor actor, long id) {
		RequestRecord record = lockEditable(actor, id, null);
		if (!requests.delete(id, record.state().version())) {
			throw versionConflict();
		}
		requests.deleteHistory(id);
		return new DeleteFuelStationRequestResponse(id);
	}

	private FuelStationMutationResponse submitted(Actor actor, long id, String ownerId, RequestState pending,
		FuelStationProposalDto proposal,
		Instant now) {
		String proposalJson = pending.proposalJson();
		String hash = FuelStationAssetService.sha256(proposalJson.getBytes(StandardCharsets.UTF_8));
		FuelStationRevisionResponse revision = requests.appendRevision(id, proposalJson, hash, now);
		var state = state(pending.status(), pending.version(), proposal, revision.id(), hash, pending.reason());
		if (!requests.update(id, pending.version(), state, now)) {
			throw versionConflict();
		}
		requests.appendActivity(id, actor.key(), SUBMIT, state.status(), proposal.reason(), now);
		return mutation(actor, id, ownerId, state, revision);
	}

	private RequestRecord lockEditable(Actor actor, long id, FuelStationDraftMutationRequest change) {
		actor.requireCreate();
		if (change != null && change.version() == null) {
			throw FuelStationException.validation("version", "Validation.Failed", "The version is required.", Map.of());
		}
		RequestRecord record = requests.lockById(id).orElseThrow(FuelStationCreationRequestService::notFound);
		RequestState state = record.state();
		FuelRequestPolicy.requireVisible(actor, record.ownerId(), state.status());
		actor.requireOwner(record.ownerId());
		if (!FuelRequestPolicy.editable(state.status())) {
			throw FuelStationException.conflict(CODE + "InvalidTransition",
				"The request cannot be changed in its current status.");
		}
		if (change != null && (change.version() != state.version() || (change.draftRevisionId() != null
			&& !Objects.equals(change.draftRevisionId(), FuelRequestPolicy.draftRevisionId(state.status(), state.version()))))) {
			throw versionConflict();
		}
		return record;
	}

	private void write(RequestRecord record, RequestState state, Instant now) {
		if (!requests.update(record.id(), record.state().version(), state, now)) {
			throw versionConflict();
		}
	}

	private FuelStationProposalDto stored(RequestRecord record) {
		return json.readValue(record.state().proposalJson(), FuelStationProposalDto.class);
	}

	private RequestState state(String status, int version, FuelStationProposalDto proposal, Long revisionId, String revisionHash,
		String reason) {
		return new RequestState(status, version, proposal.name(), json.writeValueAsString(proposal), proposal.imageFileId(),
			proposal.baremFileId(), revisionId, revisionHash, null, reason);
	}

	private static FuelStationMutationResponse mutation(Actor actor, long id, String ownerId, RequestState state,
		FuelStationRevisionResponse revision) {
		return new FuelStationMutationResponse(id, state.version(), FuelRequestPolicy.draftRevisionId(state.status(), state.version()),
			revision,
			new Workflow(state.status(), FuelRequestPolicy.availableActions(actor, ownerId, state.status())),
			state.officialStationId());
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private static FuelStationException notFound() {
		return FuelStationException.notFound(CODE + "NotFound", "The fuel station request was not found.");
	}

	private static FuelStationException versionConflict() {
		return FuelStationException.conflict(CODE + "VersionConflict", "The request was changed by someone else. Reload it.");
	}
}
