package com.orca.backend.features.postpaid.service;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.MutationAction;
import com.orca.backend.features.postpaid.dto.PostpaidActivityDto;
import com.orca.backend.features.postpaid.dto.PostpaidActivityMetadataDto;
import com.orca.backend.features.postpaid.repository.PostpaidActivityRepository;
import com.orca.backend.features.postpaid.repository.PostpaidActivityRepository.ActivityRecord;
import com.orca.backend.features.postpaid.repository.PostpaidActivityRepository.NewActivity;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository.PeriodRecord;

/** Activity history (D20, D24): exactly one entry per successful mutation, written in the mutation's transaction. */
@Service
public class PostpaidActivityService {

	private final PostpaidActivityRepository activities;

	public PostpaidActivityService(PostpaidActivityRepository activities) {
		this.activities = activities;
	}

	/** {@code close} or {@code updateClosing} entry with the period's dates after the change. */
	@Transactional(propagation = Propagation.MANDATORY)
	public long recordClosing(MutationAction action, PeriodRecord period, PostpaidActor actor, Instant occurredAt) {
		if (action != MutationAction.CLOSE && action != MutationAction.UPDATE_CLOSING) {
			throw new IllegalArgumentException("Not a closing action: " + action);
		}
		return insert(action, period, actor, occurredAt, null, null);
	}

	/** {@code recordPayment} or {@code updatePayment} entry; {@code amount} is the saved amount of payment {@code paymentNo}. */
	@Transactional(propagation = Propagation.MANDATORY)
	public long recordPayment(MutationAction action, PeriodRecord period, int paymentNo, long amount, PostpaidActor actor,
		Instant occurredAt) {
		if (action != MutationAction.RECORD_PAYMENT && action != MutationAction.UPDATE_PAYMENT) {
			throw new IllegalArgumentException("Not a payment action: " + action);
		}
		return insert(action, period, actor, occurredAt, paymentNo, amount);
	}

	/** History of the period, newest first, then {@code id} descending (K5). */
	public List<PostpaidActivityDto> history(long periodId) {
		return activities.findByPeriod(periodId).stream().map(PostpaidActivityService::toDto).toList();
	}

	private long insert(MutationAction action, PeriodRecord period, PostpaidActor actor, Instant occurredAt, Integer paymentNo,
		Long amount) {
		String content = PostpaidText.activity(action, period.startDate(), period.endDate(), paymentNo, amount);
		return activities.insert(new NewActivity(period.id(), action, content, actor.id(), occurredAt, period.startDate(),
			period.endDate(), paymentNo, amount));
	}

	private static PostpaidActivityDto toDto(ActivityRecord activity) {
		return new PostpaidActivityDto(activity.id(), activity.action(), activity.content(), PostpaidActorResolver.ref(activity.actorId()),
			activity.occurredAt(),
			new PostpaidActivityMetadataDto(activity.startDate(), activity.endDate(), activity.paymentNo(), activity.amount()));
	}
}
