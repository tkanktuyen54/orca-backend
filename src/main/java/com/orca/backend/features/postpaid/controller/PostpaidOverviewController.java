package com.orca.backend.features.postpaid.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidOverviewService;
import com.orca.backend.features.postpaid.service.PostpaidOverviewService.MonthPeriods;
import com.orca.backend.features.postpaid.service.PostpaidOverviewService.Overview;
import com.orca.backend.features.postpaid.service.PostpaidWorkbookExporter;

/** Overview of a supplier, periods of one month and the export report (M2–M4). Export follows {@code postpaid.view} (D6). */
@PostpaidEndpoint
public class PostpaidOverviewController {

	private final PostpaidActorResolver actors;
	private final PostpaidOverviewService overviews;
	private final PostpaidWorkbookExporter exporter;

	public PostpaidOverviewController(PostpaidActorResolver actors, PostpaidOverviewService overviews,
		PostpaidWorkbookExporter exporter) {
		this.actors = actors;
		this.overviews = overviews;
		this.exporter = exporter;
	}

	@GetMapping(PostpaidApiContract.SUPPLIER_OVERVIEW)
	PostpaidSuccessResponse<Overview> overview(@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader,
		@PathVariable long supplierId, @RequestParam(required = false) String flow, @RequestParam(required = false) Integer year) {
		actors.resolve(actorHeader).requireView();
		return PostpaidResponseFactory.success(overviews.overview(supplierId, PostpaidFlow.parse(flow), year));
	}

	@GetMapping(PostpaidApiContract.SUPPLIER_MONTH_PERIODS)
	PostpaidSuccessResponse<MonthPeriods> monthPeriods(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader, @PathVariable long supplierId,
		@PathVariable String month, @RequestParam(required = false) String flow) {
		var actor = actors.resolve(actorHeader).requireView();
		return PostpaidResponseFactory.success(overviews.monthPeriods(supplierId, PostpaidFlow.parse(flow), month, actor));
	}

	@PostMapping(PostpaidApiContract.SUPPLIER_EXPORTS)
	ResponseEntity<byte[]> export(@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader,
		@PathVariable long supplierId, @Valid @RequestBody ExportRequest request) {
		var actor = actors.resolve(actorHeader).requireView();
		var report = overviews.report(supplierId, PostpaidFlow.parse(request.flow()), request.year(), actor);
		return PostpaidResponseFactory.workbook(
			PostpaidWorkbookExporter.fileName(report.overview().supplier().code(), report.overview().year()), exporter.export(report));
	}

	/** Body of {@code POST P/suppliers/{supplierId}/exports}: {@code flow} defaults to {@code purchase}, {@code year} is required. */
	record ExportRequest(String flow, @NotNull Integer year) {
	}
}
