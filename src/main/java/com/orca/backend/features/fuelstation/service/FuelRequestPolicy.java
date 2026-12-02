package com.orca.backend.features.fuelstation.service;

import java.util.ArrayList;
import java.util.List;

import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;

public final class FuelRequestPolicy {

	public static final String DRAFT = "draft";
	public static final String PENDING_APPROVAL = "pendingApproval";
	public static final String CONFIRMED = "confirmed";
	public static final String REJECTED = "rejected";
	public static final String REVOKED = "revoked";
	public static final List<String> STATES = List.of(DRAFT, PENDING_APPROVAL, CONFIRMED, REJECTED, REVOKED);
	public static final String REQUEST_CODE_PREFIX = "YC-CD-";

	private FuelRequestPolicy() {
	}

	public static String requestCode(long id) {
		return REQUEST_CODE_PREFIX + id;
	}

	public static boolean editable(String status) {
		return DRAFT.equals(status) || REJECTED.equals(status) || REVOKED.equals(status);
	}

	public static Long draftRevisionId(String status, int version) {
		return editable(status) ? (long) version : null;
	}

	public static void requireVisible(Actor actor, String ownerId, String status) {
		actor.requireRequests();
		if (DRAFT.equals(status) && !actor.owns(ownerId)) {
			throw FuelStationException.notFound("InternalFuelStationRequest.NotFound", "The fuel station request was not found.");
		}
	}

	public static List<String> availableActions(Actor actor, String ownerId, String status) {
		boolean ownerCanCreate = actor.permissions().create() && actor.owns(ownerId);
		if (ownerCanCreate && editable(status)) {
			return List.of("update", "submit", "delete");
		}
		if (!PENDING_APPROVAL.equals(status)) {
			return List.of();
		}
		List<String> actions = new ArrayList<>(3);
		if (ownerCanCreate) {
			actions.add("revoke");
		}
		if (actor.permissions().approve()) {
			actions.add("approve");
			actions.add("reject");
		}
		return List.copyOf(actions);
	}
}
