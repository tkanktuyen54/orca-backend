package com.orca.backend.features.fuelstation.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.orca.backend.features.fuelstation.dto.request.FuelStationBulkActionRequest;
import com.orca.backend.features.fuelstation.dto.request.FuelStationDecisionRequest;
import com.orca.backend.features.fuelstation.dto.response.FuelStationBulkActionResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationBulkActionResponse.BulkSkipped;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelStationListRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;

/** Not transactional: each row commits through its own {@link FuelDecisionService} transaction. */
@Service
public class FuelStationBulkActionService {

	static final int TARGET_LIMIT = 5000;
	static final int SKIPPED_DETAIL_LIMIT = 50;

	private final FuelStationDecisionService decisions;
	private final FuelStationListRepository reader;
	private final FuelStationRequestRepository requests;

	FuelStationBulkActionService(FuelStationDecisionService decisions, FuelStationListRepository reader,
		FuelStationRequestRepository requests) {
		this.decisions = decisions;
		this.reader = reader;
		this.requests = requests;
	}

	public FuelStationBulkActionResponse execute(Actor actor, FuelStationBulkActionRequest body) {
		actor.requireApprove();
		String action = body == null ? null : body.action();
		if (!FuelStationDecisionService.APPROVE.equals(action) && !FuelStationDecisionService.REJECT.equals(action)) {
			throw FuelStationException.validation("action", "Validation.Failed", "The bulk action must be approve or reject.",
				Map.of());
		}
		String reason = FuelStationDecisionService.reason(new FuelStationDecisionRequest(null, body.reason()),
			FuelStationDecisionService.REJECT.equals(action), "InternalFuelStationRequest.ReasonTooLong");
		var decision = new FuelStationDecisionRequest(null, reason);
		List<Long> targets = targets(actor, body);
		List<Long> succeeded = new ArrayList<>();
		List<BulkSkipped> skipped = new ArrayList<>();
		int skippedCount = 0;
		for (long id : targets) {
			try {
				if (FuelStationDecisionService.APPROVE.equals(action)) {
					decisions.approve(actor, id, decision);
				} else {
					decisions.reject(actor, id, decision);
				}
				succeeded.add(id);
			} catch (FuelStationException error) {
				skippedCount++;
				if (skipped.size() < SKIPPED_DETAIL_LIMIT) {
					skipped.add(skippedRow(actor, id, error));
				}
			}
		}
		return new FuelStationBulkActionResponse(targets.size(), succeeded.size(), skippedCount, List.copyOf(succeeded),
			List.copyOf(skipped));
	}

	private List<Long> targets(Actor actor, FuelStationBulkActionRequest body) {
		Set<Long> excluded = positiveIds("excludedIds", body.excludedIds());
		List<Long> targets;
		if (Boolean.TRUE.equals(body.allMatching())) {
			targets = reader.findPendingRequestTargets(actor, body.filters(), excluded, TARGET_LIMIT + 1);
		} else {
			Set<Long> ids = positiveIds("ids", body.ids());
			ids.removeAll(excluded);
			if (ids.isEmpty()) {
				throw FuelStationException.validation("ids", "Validation.Failed", "Select at least one request.", Map.of());
			}
			targets = List.copyOf(ids);
		}
		if (targets.size() > TARGET_LIMIT) {
			throw FuelStationException.validation("ids", "Validation.Failed",
				"A bulk action can process at most 5,000 requests.", Map.of("maxCount", TARGET_LIMIT));
		}
		return targets;
	}

	private BulkSkipped skippedRow(Actor actor, long id, FuelStationException error) {
		// Hidden or missing rows expose neither their code nor their status.
		String status = "InternalFuelStationRequest.NotFound".equals(error.code()) ? null
			: requests.findById(id).map(request -> request.state().status()).orElse(null);
		return new BulkSkipped(id, status == null ? null : FuelRequestPolicy.requestCode(id), status, error.code());
	}

	private static Set<Long> positiveIds(String field, List<Long> values) {
		Set<Long> ids = new LinkedHashSet<>();
		if (values == null) {
			return ids;
		}
		for (Long value : values) {
			if (value == null || value < 1) {
				throw FuelStationException.validation(field, "Validation.Failed", "Request IDs must be positive integers.",
					Map.of());
			}
			ids.add(value);
		}
		if (ids.size() > TARGET_LIMIT) {
			throw FuelStationException.validation(field, "Validation.Failed",
				"A bulk action can process at most 5,000 requests.", Map.of("maxCount", TARGET_LIMIT));
		}
		return ids;
	}
}
