package com.orca.backend.features.postpaid.controller;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.controller.PostpaidResponseFactory.success;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidActivityDto;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidPeriodDetailDto;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidPeriodService;

/** {@code open-period}, {@code periods/{periodId}} and {@code periods/{periodId}/activity-history} for actors with view. */
@PostpaidEndpoint
class PostpaidPeriodController {

	private final PostpaidActorResolver actors;
	private final PostpaidPeriodService periods;

	PostpaidPeriodController(PostpaidActorResolver actors, PostpaidPeriodService periods) {
		this.actors = actors;
		this.periods = periods;
	}

	@GetMapping(PostpaidApiContract.SUPPLIER_OPEN_PERIOD)
	PostpaidSuccessResponse<PostpaidPeriodDetailDto> openPeriod(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long supplierId, @RequestParam(required = false) String flow) {
		var viewer = actors.resolve(actor).requireView();
		return success(periods.openPeriod(viewer, supplierId, PostpaidFlow.parse(flow)));
	}

	@GetMapping(PostpaidApiContract.PERIOD)
	PostpaidSuccessResponse<PostpaidPeriodDetailDto> period(@RequestHeader(name = ACTOR_HEADER, required = false) String actor,
		@PathVariable long periodId) {
		return success(periods.period(actors.resolve(actor).requireView(), periodId));
	}

	@GetMapping(PostpaidApiContract.PERIOD_ACTIVITY_HISTORY)
	PostpaidSuccessResponse<List<PostpaidActivityDto>> activityHistory(
		@RequestHeader(name = ACTOR_HEADER, required = false) String actor, @PathVariable long periodId) {
		actors.resolve(actor).requireView();
		return success(periods.activityHistory(periodId));
	}
}
