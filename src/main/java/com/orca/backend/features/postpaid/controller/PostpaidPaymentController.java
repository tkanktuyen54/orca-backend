package com.orca.backend.features.postpaid.controller;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.response.PostpaidMutationResponse;
import com.orca.backend.features.postpaid.dto.response.PostpaidSuccessResponse;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidPaymentService;
import com.orca.backend.features.postpaid.service.PostpaidPaymentService.PaymentRequest;
import com.orca.backend.features.postpaid.service.PostpaidPaymentService.PaymentSummary;

/** Payment modal (M11, UC12.05.04); every route needs {@code postpaid.pay}. */
@PostpaidEndpoint
public class PostpaidPaymentController {

	private final PostpaidActorResolver actors;
	private final PostpaidPaymentService payments;

	public PostpaidPaymentController(PostpaidActorResolver actors, PostpaidPaymentService payments) {
		this.actors = actors;
		this.payments = payments;
	}

	@GetMapping(PostpaidApiContract.PERIOD_PAYMENT_SUMMARY)
	PostpaidSuccessResponse<PaymentSummary> summary(@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actor,
		@PathVariable long periodId, @RequestParam(required = false) Long paymentId) {
		actors.resolve(actor).requirePay();
		return PostpaidResponseFactory.success(payments.summary(periodId, paymentId));
	}

	@PostMapping(PostpaidApiContract.PERIOD_PAYMENTS)
	PostpaidSuccessResponse<PostpaidMutationResponse> record(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actor, @PathVariable long periodId,
		@Valid @RequestBody PaymentRequest request) {
		return PostpaidResponseFactory.success(payments.record(periodId, request, actors.resolve(actor).requirePay()));
	}

	@PutMapping(PostpaidApiContract.PERIOD_PAYMENT)
	PostpaidSuccessResponse<PostpaidMutationResponse> update(
		@RequestHeader(name = PostpaidApiContract.ACTOR_HEADER, required = false) String actor, @PathVariable long periodId,
		@PathVariable long paymentId, @Valid @RequestBody PaymentRequest request) {
		return PostpaidResponseFactory.success(payments.update(periodId, paymentId, request, actors.resolve(actor).requirePay()));
	}
}
