package com.orca.backend.features.fuelstation.controller;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.REQUESTS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.success;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.workbook;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import com.orca.backend.features.fuelstation.dto.request.FuelStationListFilterRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelStationRequestListItemResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationRequestPageResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationSuccessResponse;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationListService;

@FuelStationEndpoint
@RequestMapping(REQUESTS)
class FuelStationRequestListController {

	private final FuelStationActorResolver identity;
	private final FuelStationListService lists;

	FuelStationRequestListController(FuelStationActorResolver identity, FuelStationListService lists) {
		this.identity = identity;
		this.lists = lists;
	}

	@GetMapping
	FuelStationSuccessResponse<FuelStationRequestPageResponse<FuelStationRequestListItemResponse>> requests(
		@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@ModelAttribute FuelStationListFilterRequest filters) {
		return success(lists.requests(identity.resolve(actor), filters));
	}

	@PostMapping("/exports")
	ResponseEntity<byte[]> exportRequests(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@RequestBody(required = false) FuelStationListFilterRequest filters) {
		return workbook("yeu-cau-cay-dau.xlsx", lists.exportRequests(identity.resolve(actor), filters));
	}
}
