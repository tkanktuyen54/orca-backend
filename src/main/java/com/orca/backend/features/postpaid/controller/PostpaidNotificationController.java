package com.orca.backend.features.postpaid.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.response.PostpaidNotificationPageResponse;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidNotificationService;

/** In-app notifications of the current actor (D15); no panel and no mark-as-read endpoint yet. */
@PostpaidEndpoint
public class PostpaidNotificationController {

	private final PostpaidActorResolver actors;
	private final PostpaidNotificationService notifications;

	public PostpaidNotificationController(PostpaidActorResolver actors, PostpaidNotificationService notifications) {
		this.actors = actors;
		this.notifications = notifications;
	}

	@GetMapping(PostpaidApiContract.NOTIFICATIONS)
	PostpaidSuccessResponse<PostpaidNotificationPageResponse> inbox(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actor,
		@RequestParam(defaultValue = "false") boolean unreadOnly) {
		return PostpaidResponseFactory.success(notifications.inbox(actors.resolve(actor).requireView(), unreadOnly));
	}
}
