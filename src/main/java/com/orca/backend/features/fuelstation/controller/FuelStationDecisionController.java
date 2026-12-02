package com.orca.backend.features.fuelstation.controller;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.REQUESTS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.success;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.orca.backend.features.fuelstation.dto.request.FuelStationDecisionRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelStationMutationResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationDecisionService;

@FuelStationEndpoint
@RequestMapping(REQUESTS)
class FuelStationDecisionController {

	private final FuelStationActorResolver identity;
	private final FuelStationDecisionService decisions;

	FuelStationDecisionController(FuelStationActorResolver identity, FuelStationDecisionService decisions) {
		this.identity = identity;
		this.decisions = decisions;
	}

	@PostMapping("/{id}/approve")
	FuelStationSuccessResponse<FuelStationMutationResponse> approve(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id, @RequestBody(required = false) FuelStationDecisionRequest decision) {
		return success(decisions.approve(identity.resolve(actor), id, decision));
	}

	@PostMapping("/{id}/reject")
	FuelStationSuccessResponse<FuelStationMutationResponse> reject(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id, @RequestBody(required = false) FuelStationDecisionRequest decision) {
		return success(decisions.reject(identity.resolve(actor), id, decision));
	}
}
