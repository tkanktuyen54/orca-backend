package com.orca.backend.features.postpaid.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.response.PostpaidDemoResetResponse;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidDemoSeeder;
import com.orca.backend.features.postpaid.service.PostpaidProperties;

/** {@code POST P/demo/reset}: off unless {@code orca.postpaid.demo.reset-enabled=true}, and then only for {@code admin} (K6). */
@PostpaidEndpoint
public class PostpaidDemoController {

	private final PostpaidActorResolver actors;
	private final PostpaidDemoSeeder seeder;
	private final boolean resetEnabled;

	public PostpaidDemoController(PostpaidActorResolver actors, PostpaidDemoSeeder seeder, PostpaidProperties properties) {
		this.actors = actors;
		this.seeder = seeder;
		this.resetEnabled = properties.demo().resetEnabled();
	}

	@PostMapping(PostpaidApiContract.DEMO_RESET)
	PostpaidSuccessResponse<PostpaidDemoResetResponse> reset(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actorHeader) {
		if (!resetEnabled) {
			throw PostpaidException.of(PostpaidError.MODULE_DISABLED);
		}
		actors.resolve(actorHeader).requireAll();
		return PostpaidResponseFactory.success(seeder.reset());
	}
}
