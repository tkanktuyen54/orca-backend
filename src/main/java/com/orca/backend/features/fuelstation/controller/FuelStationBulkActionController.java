package com.orca.backend.features.fuelstation.controller;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.REQUESTS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.success;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.orca.backend.features.fuelstation.dto.request.FuelStationBulkActionRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelStationBulkActionResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationBulkActionService;

@FuelStationEndpoint
@RequestMapping(REQUESTS)
class FuelStationBulkActionController {

	private final FuelStationActorResolver identity;
	private final FuelStationBulkActionService bulk;

	FuelStationBulkActionController(FuelStationActorResolver identity, FuelStationBulkActionService bulk) {
		this.identity = identity;
		this.bulk = bulk;
	}

	@PostMapping("/bulk-actions")
	FuelStationSuccessResponse<FuelStationBulkActionResponse> execute(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestBody(required = false) FuelStationBulkActionRequest body) {
		return success(bulk.execute(identity.resolve(actor), body));
	}
}
