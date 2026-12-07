package com.orca.backend.features.postpaid.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.PostpaidActivityDto;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidPeriodDetailDto;

/** Period reads of UC12.05.02: the open period (M5), a closed period (M6–M9) and its activity history (SC-08). */
@Service
public class PostpaidPeriodService {

	private final PostpaidLedgerService ledgers;
	private final PostpaidActivityService activities;

	public PostpaidPeriodService(PostpaidLedgerService ledgers, PostpaidActivityService activities) {
		this.ledgers = ledgers;
		this.activities = activities;
	}

	/** Open period of the supplier, or {@code null} when it has never had an order or is closed through today (D22). */
	@Transactional(readOnly = true)
	public PostpaidPeriodDetailDto openPeriod(PostpaidActor actor, long supplierId, PostpaidFlow flow) {
		var ledger = ledgers.load(supplierId, flow);
		return ledger.open().map(period -> ledgers.detail(ledger, period, actor)).orElse(null);
	}

	@Transactional(readOnly = true)
	public PostpaidPeriodDetailDto period(PostpaidActor actor, long periodId) {
		return ledgers.detail(ledgers.loadForPeriod(periodId), periodId, actor);
	}

	/** History of the period, newest first then {@code id} descending (K5); 404 {@code PeriodNotFound} for an unknown period. */
	@Transactional(readOnly = true)
	public List<PostpaidActivityDto> activityHistory(long periodId) {
		ledgers.requirePeriod(periodId);
		return activities.history(periodId);
	}
}
