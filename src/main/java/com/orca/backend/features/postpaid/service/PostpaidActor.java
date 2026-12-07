package com.orca.backend.features.postpaid.service;

import com.orca.backend.features.postpaid.dto.PostpaidActorRefDto;
import com.orca.backend.features.postpaid.dto.PostpaidPermissionsDto;
import com.orca.backend.features.postpaid.exception.PostpaidException;

/** Demo actor of D6; {@code postpaid.close} includes editing closings and documents, {@code postpaid.pay} editing payments. */
public record PostpaidActor(long id, String username, String fullName, boolean canView, boolean canClose, boolean canPay) {

	public PostpaidActorRefDto ref() {
		return new PostpaidActorRefDto(id, username, fullName);
	}

	public PostpaidPermissionsDto permissions() {
		return new PostpaidPermissionsDto(canView, canClose, canPay);
	}

	public PostpaidActor requireView() {
		return require(canView);
	}

	public PostpaidActor requireClose() {
		return require(canClose);
	}

	public PostpaidActor requirePay() {
		return require(canPay);
	}

	/** Demo reset needs all three permissions, which only {@code admin} has. */
	public PostpaidActor requireAll() {
		return require(canView && canClose && canPay);
	}

	private PostpaidActor require(boolean granted) {
		if (!granted) {
			throw PostpaidException.forbidden();
		}
		return this;
	}
}
