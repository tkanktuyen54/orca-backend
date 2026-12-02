package com.orca.backend.features.fuelstation.controller;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.CREATION_REQUESTS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.success;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.orca.backend.features.fuelstation.dto.FuelStationProposalDto;
import com.orca.backend.features.fuelstation.dto.request.CreateFuelStationDraftRequest;
import com.orca.backend.features.fuelstation.dto.request.FuelStationDecisionRequest;
import com.orca.backend.features.fuelstation.dto.request.FuelStationDraftMutationRequest;
import com.orca.backend.features.fuelstation.dto.response.DeleteFuelStationRequestResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationMutationResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationCreationRequestService;
import com.orca.backend.features.fuelstation.service.FuelStationDecisionService;

@FuelStationEndpoint
@RequestMapping(CREATION_REQUESTS)
class FuelStationCreationRequestController {

	private final FuelStationActorResolver identity;
	private final FuelStationCreationRequestService creation;
	private final FuelStationDecisionService decisions;

	FuelStationCreationRequestController(FuelStationActorResolver identity, FuelStationCreationRequestService creation,
		FuelStationDecisionService decisions) {
		this.identity = identity;
		this.creation = creation;
		this.decisions = decisions;
	}

	@PostMapping
	FuelStationSuccessResponse<FuelStationMutationResponse> createDraft(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestBody(required = false) CreateFuelStationDraftRequest draft) {
		return success(creation.createDraft(identity.resolve(actor), draft));
	}

	@PutMapping("/{id}/draft")
	FuelStationSuccessResponse<FuelStationMutationResponse> updateDraft(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id, @RequestBody FuelStationDraftMutationRequest change) {
		return success(creation.updateDraft(identity.resolve(actor), id, change));
	}

	@PostMapping("/submissions")
	FuelStationSuccessResponse<FuelStationMutationResponse> submitNew(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestBody FuelStationProposalDto proposal) {
		return success(creation.submitNew(identity.resolve(actor), proposal));
	}

	@PostMapping("/{id}/submit")
	FuelStationSuccessResponse<FuelStationMutationResponse> submitExisting(
		@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id, @RequestBody FuelStationDraftMutationRequest change) {
		return success(creation.submitExisting(identity.resolve(actor), id, change));
	}

	@DeleteMapping("/{id}")
	FuelStationSuccessResponse<DeleteFuelStationRequestResponse> delete(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id) {
		return success(creation.delete(identity.resolve(actor), id));
	}

	@PostMapping("/{id}/revoke")
	FuelStationSuccessResponse<FuelStationMutationResponse> revoke(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id, @RequestBody(required = false) FuelStationDecisionRequest decision) {
		return success(decisions.revoke(identity.resolve(actor), id, decision));
	}
}
