package com.orca.backend.features.postpaid.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidSupplierRefDto;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidLookupService;
import com.orca.backend.features.postpaid.service.PostpaidLookupService.Lookups;
import com.orca.backend.features.postpaid.service.PostpaidLookupService.Years;

/** Lookups, supplier dropdown and year dropdown of the overview (M1–M3). */
@PostpaidEndpoint
public class PostpaidLookupController {

	private final PostpaidActorResolver actors;
	private final PostpaidLookupService lookups;

	public PostpaidLookupController(PostpaidActorResolver actors, PostpaidLookupService lookups) {
		this.actors = actors;
		this.lookups = lookups;
	}

	@GetMapping(PostpaidApiContract.LOOKUPS)
	PostpaidSuccessResponse<Lookups> lookups(@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader,
		@RequestParam(required = false) String flow) {
		var actor = actors.resolve(actorHeader).requireView();
		return PostpaidResponseFactory.success(lookups.lookups(actor, PostpaidFlow.parse(flow)));
	}

	@GetMapping(PostpaidApiContract.SUPPLIERS)
	PostpaidSuccessResponse<List<PostpaidSupplierRefDto>> suppliers(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader,
		@RequestParam(required = false) String flow, @RequestParam(required = false) String search) {
		actors.resolve(actorHeader).requireView();
		return PostpaidResponseFactory.success(lookups.suppliers(PostpaidFlow.parse(flow), search));
	}

	@GetMapping(PostpaidApiContract.SUPPLIER_YEARS)
	PostpaidSuccessResponse<Years> years(@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader,
		@PathVariable long supplierId, @RequestParam(required = false) String flow) {
		actors.resolve(actorHeader).requireView();
		return PostpaidResponseFactory.success(lookups.years(supplierId, PostpaidFlow.parse(flow)));
	}
}
