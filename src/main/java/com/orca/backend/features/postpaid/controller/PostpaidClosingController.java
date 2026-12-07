package com.orca.backend.features.postpaid.controller;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.response.PostpaidMutationResponse;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidClosingService;
import com.orca.backend.features.postpaid.service.PostpaidClosingService.ClosingPreview;

/** Closing modal (M10, UC12.05.03): create and update previews and saves; every route needs {@code postpaid.close}. */
@PostpaidEndpoint
public class PostpaidClosingController {

	private final PostpaidActorResolver actors;
	private final PostpaidClosingService closings;

	public PostpaidClosingController(PostpaidActorResolver actors, PostpaidClosingService closings) {
		this.actors = actors;
		this.closings = closings;
	}

	@GetMapping(PostpaidApiContract.SUPPLIER_CLOSING_PREVIEW)
	PostpaidSuccessResponse<ClosingPreview> previewCreate(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader, @PathVariable long supplierId,
		@RequestParam(required = false) String flow,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
		actors.resolve(actorHeader).requireClose();
		return PostpaidResponseFactory.success(closings.previewCreate(supplierId, PostpaidFlow.parse(flow), endDate));
	}

	@PostMapping(PostpaidApiContract.SUPPLIER_CLOSINGS)
	PostpaidSuccessResponse<PostpaidMutationResponse> create(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader, @PathVariable long supplierId,
		@RequestParam(required = false) String flow, @Valid @RequestBody CreateClosingRequest request) {
		var actor = actors.resolve(actorHeader).requireClose();
		var parsedFlow = PostpaidFlow.parse(flow);
		return PostpaidResponseFactory.success(closings.create(actor, supplierId, parsedFlow, request.version(), request.endDate(),
			documentIds(request.documentIds())));
	}

	@GetMapping(PostpaidApiContract.PERIOD_CLOSING_PREVIEW)
	PostpaidSuccessResponse<ClosingPreview> previewUpdate(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader, @PathVariable long periodId,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
		actors.resolve(actorHeader).requireClose();
		return PostpaidResponseFactory.success(closings.previewUpdate(periodId, endDate));
	}

	@PutMapping(PostpaidApiContract.PERIOD_CLOSING)
	PostpaidSuccessResponse<PostpaidMutationResponse> update(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader, @PathVariable long periodId,
		@Valid @RequestBody UpdateClosingRequest request) {
		var actor = actors.resolve(actorHeader).requireClose();
		return PostpaidResponseFactory.success(
			closings.update(actor, periodId, request.version(), request.endDate(), documentIds(request.documentIds())));
	}

	private static List<Long> documentIds(List<Long> ids) {
		if (ids == null) {
			return List.of();
		}
		if (ids.stream().anyMatch(Objects::isNull)) {
			throw PostpaidException.invalid("documentIds", "Giá trị không hợp lệ.");
		}
		return ids;
	}

	/** Body of {@code POST …/closings}; {@code documentIds} is optional. */
	record CreateClosingRequest(@NotNull Integer version, LocalDate endDate, List<Long> documentIds) {
	}

	/** Body of {@code PUT …/closing}; {@code documentIds} is the whole list after the edit. */
	record UpdateClosingRequest(@NotNull Integer version, LocalDate endDate, @NotNull List<Long> documentIds) {
	}
}
