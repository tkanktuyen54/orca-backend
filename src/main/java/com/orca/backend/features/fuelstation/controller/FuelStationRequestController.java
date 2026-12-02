package com.orca.backend.features.fuelstation.controller;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.REQUESTS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.success;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.orca.backend.features.fuelstation.dto.response.FuelStationActivityResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationRequestDetailResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationDetailService;

@FuelStationEndpoint
@RequestMapping(REQUESTS)
class FuelStationRequestController {

	private final FuelStationActorResolver identity;
	private final FuelStationDetailService details;

	FuelStationRequestController(FuelStationActorResolver identity, FuelStationDetailService details) {
		this.identity = identity;
		this.details = details;
	}

	@GetMapping("/{id:\\d+}")
	FuelStationSuccessResponse<FuelStationRequestDetailResponse> request(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id) {
		return success(details.request(identity.resolve(actor), id));
	}

	@GetMapping("/{id:\\d+}/draft")
	FuelStationSuccessResponse<FuelStationRequestDetailResponse> draft(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id) {
		return success(details.draft(identity.resolve(actor), id));
	}

	@GetMapping("/{id:\\d+}/activity-history")
	FuelStationSuccessResponse<List<FuelStationActivityResponse>> activityHistory(
		@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id) {
		return success(details.activityHistory(identity.resolve(actor), id));
	}
}
