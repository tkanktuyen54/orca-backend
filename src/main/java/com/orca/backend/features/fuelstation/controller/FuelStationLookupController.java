package com.orca.backend.features.fuelstation.controller;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.STATIONS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.success;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.orca.backend.features.fuelstation.dto.response.FuelSensorOptionResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationLookupResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationLookupService;

@FuelStationEndpoint
@RequestMapping(STATIONS)
class FuelStationLookupController {

	private final FuelStationActorResolver identity;
	private final FuelStationLookupService lookups;

	FuelStationLookupController(FuelStationActorResolver identity, FuelStationLookupService lookups) {
		this.identity = identity;
		this.lookups = lookups;
	}

	@GetMapping("/lookups")
	FuelStationSuccessResponse<FuelStationLookupResponse> lookups(@RequestHeader(name = ACTOR_HEADER, required = false) String actor) {
		return success(lookups.forActor(identity.resolve(actor)));
	}

	@GetMapping("/sensors/igas/options")
	FuelStationSuccessResponse<List<FuelSensorOptionResponse>> sensors(@RequestHeader(name = ACTOR_HEADER, required = false) String actor) {
		return success(lookups.sensorOptions(identity.resolve(actor)));
	}
}
