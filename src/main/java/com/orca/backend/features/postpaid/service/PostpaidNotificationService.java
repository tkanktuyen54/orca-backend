package com.orca.backend.features.postpaid.service;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.MutationAction;
import com.orca.backend.features.postpaid.dto.PostpaidNotificationDto;
import com.orca.backend.features.postpaid.dto.response.PostpaidNotificationPageResponse;
import com.orca.backend.features.postpaid.repository.PostpaidNotificationRepository;
import com.orca.backend.features.postpaid.repository.PostpaidNotificationRepository.NewNotification;
import com.orca.backend.features.postpaid.repository.PostpaidNotificationRepository.NotificationRecord;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository.PeriodRecord;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository.SupplierRecord;

/** In-app notifications (D15, GĐ 14), written in the mutation's transaction and read per actor. */
@Service
public class PostpaidNotificationService {

	public static final int PAGE_LIMIT = 100;

	private final PostpaidNotificationRepository notifications;

	public PostpaidNotificationService(PostpaidNotificationRepository notifications) {
		this.notifications = notifications;
	}

	/**
	 * Recipients: for {@code close} and {@code updateClosing} every demo actor with {@code postpaid.pay}; for payments the period's
	 * original {@code closedBy}. The actor never notifies itself. Returns the recipient IDs in insertion order.
	 */
	public static List<Long> recipients(MutationAction action, PeriodRecord period, PostpaidActor actor) {
		var candidates = switch (action) {
			case CLOSE, UPDATE_CLOSING -> PostpaidActorResolver.all().stream().filter(PostpaidActor::canPay).map(PostpaidActor::id)
				.toList();
			case RECORD_PAYMENT, UPDATE_PAYMENT -> List.of(period.closedBy());
		};
		return candidates.stream().filter(id -> id != actor.id()).toList();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public List<Long> notify(MutationAction action, SupplierRecord supplier, PeriodRecord period, PostpaidActor actor,
		Instant createdAt) {
		String content = PostpaidText.notification(action, supplier.name(), period.startDate(), period.endDate(), actor.fullName());
		return recipients(action, period, actor).stream().map(recipient -> notifications
			.insert(new NewNotification(recipient, action, content, supplier.id(), period.id(), actor.id(), createdAt))).toList();
	}

	/** Inbox of the actor, newest first then {@code id} descending (K5), at most {@value #PAGE_LIMIT} items. */
	public PostpaidNotificationPageResponse inbox(PostpaidActor actor, boolean unreadOnly) {
		var items = notifications.findByRecipient(actor.id(), unreadOnly, PAGE_LIMIT).stream().map(PostpaidNotificationService::toDto)
			.toList();
		return new PostpaidNotificationPageResponse(items, notifications.countUnread(actor.id()));
	}

	private static PostpaidNotificationDto toDto(NotificationRecord notification) {
		return new PostpaidNotificationDto(notification.id(), notification.action(), PostpaidText.NOTIFICATION_MODULE,
			PostpaidText.NOTIFICATION_FEATURE, notification.content(), notification.supplierId(), notification.periodId(),
			PostpaidActorResolver.ref(notification.actorId()), notification.isRead(), notification.createdAt());
	}
}
