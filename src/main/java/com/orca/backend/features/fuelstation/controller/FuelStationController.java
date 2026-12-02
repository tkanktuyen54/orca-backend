package com.orca.backend.features.fuelstation.controller;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.STATIONS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.success;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.workbook;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.orca.backend.features.fuelstation.dto.request.FuelStationListFilterRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelStationDetailResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationListItemResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationPageResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationDetailService;
import com.orca.backend.features.fuelstation.service.FuelStationListService;

@FuelStationEndpoint
@RequestMapping(STATIONS)
class FuelStationController {

	private final FuelStationActorResolver identity;
	private final FuelStationListService lists;
	private final FuelStationDetailService details;

	FuelStationController(FuelStationActorResolver identity, FuelStationListService lists, FuelStationDetailService details) {
		this.identity = identity;
		this.lists = lists;
		this.details = details;
	}

	@GetMapping
	FuelStationSuccessResponse<FuelStationPageResponse<FuelStationListItemResponse>> stations(
		@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@ModelAttribute FuelStationListFilterRequest filters) {
		return success(lists.stations(identity.resolve(actor), filters));
	}

	@GetMapping("/{id:\\d+}")
	FuelStationSuccessResponse<FuelStationDetailResponse> station(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long id) {
		return success(details.station(identity.resolve(actor), id));
	}

	@PostMapping("/exports")
	ResponseEntity<byte[]> exportStations(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestBody(required = false) FuelStationListFilterRequest filters) {
		return workbook("cay-dau-noi-bo.xlsx", lists.exportStations(identity.resolve(actor), filters));
	}
}
