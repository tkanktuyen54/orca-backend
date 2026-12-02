package com.orca.backend.features.fuelstation.service;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.orca.backend.features.fuelstation.dto.FuelStationPermissionsDto;
import com.orca.backend.features.fuelstation.exception.FuelStationException;

@Component
public class FuelStationActorResolver {

	public static final String BRANCH_CODE = "DEMO";
	private static final Actor ADMIN = new Actor(1, "admin", "Quản trị viên", new FuelStationPermissionsDto(true, true, true));
	private static final List<Actor> ACTORS = List.of(ADMIN,
		new Actor(2, "creator", "Người lập yêu cầu", new FuelStationPermissionsDto(true, true, false)),
		new Actor(3, "approver", "Người phê duyệt", new FuelStationPermissionsDto(true, false, true)),
		new Actor(4, "viewer", "Người xem", new FuelStationPermissionsDto(true, false, false)));

	private final boolean localEnabled;

	public FuelStationActorResolver(@Value("${orca.fuel-stations.local-enabled:true}") boolean localEnabled) {
		this.localEnabled = localEnabled;
	}

	public Actor resolve(String header) {
		if (!localEnabled) {
			throw FuelStationException.notFound("InternalFuelStation.ModuleDisabled", "The local fuel station module is disabled.");
		}
		if (header == null) {
			return ADMIN;
		}
		return ACTORS.stream().filter(actor -> actor.key().equals(header)).findFirst()
			.orElseThrow(FuelStationException::forbidden);
	}

	public static Optional<Actor> findActor(String ownerId) {
		return ACTORS.stream().filter(actor -> actor.owns(ownerId)).findFirst();
	}

	public record Actor(long id, String key, String name, FuelStationPermissionsDto permissions) {
		public List<String> ownerKeys() {
			return List.of(key, Long.toString(id));
		}

		public boolean owns(String ownerId) {
			return key.equals(ownerId) || Long.toString(id).equals(ownerId);
		}

		public void requireView() {
			if (!permissions.view()) {
				throw FuelStationException.forbidden();
			}
		}

		public void requireRequests() {
			if (!permissions.view() || !(permissions.create() || permissions.approve())) {
				throw FuelStationException.forbidden();
			}
		}

		public void requireCreate() {
			if (!permissions.create()) {
				throw FuelStationException.forbidden();
			}
		}

		public void requireApprove() {
			if (!permissions.approve()) {
				throw FuelStationException.forbidden();
			}
		}

		public void requireOwner(String ownerId) {
			if (!owns(ownerId)) {
				throw FuelStationException.forbidden();
			}
		}
	}
}
