package com.orca.backend.features.fuelstation.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.orca.backend.features.fuelstation.dto.FuelStationPermissionsDto;
import com.orca.backend.features.fuelstation.dto.response.FuelRepresentativeResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelSensorOptionResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationLookupResponse;
import com.orca.backend.features.fuelstation.dto.response.FuelStationLookupResponse.ActorSummary;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;

@Component
public class FuelStationLookupService {

	private static final List<FuelRepresentativeResponse> REPRESENTATIVES = List.of(
		new FuelRepresentativeResponse(1, "NV-DEMO-001", "Nguyễn Văn An", "Quản lý trạm", null),
		new FuelRepresentativeResponse(2, "NV-DEMO-002", "Trần Thị Bình", "Điều phối viên", null),
		new FuelRepresentativeResponse(3, "NV-DEMO-003", "Lê Minh Châu", "Nhân viên vận hành", null));
	private static final List<Sensor> SENSORS = List.of(
		new Sensor("IGAS-DEMO-001", "IGAS-DEMO-001", "Cảm biến iGAS 01", true, new BigDecimal("40")),
		new Sensor("IGAS-DEMO-002", "IGAS-DEMO-002", "Cảm biến iGAS 02", true, new BigDecimal("65")),
		new Sensor("IGAS-DEMO-OFFLINE", "IGAS-DEMO-OFFLINE", "Cảm biến iGAS ngoại tuyến", false, null),
		new Sensor("IGAS-DEMO-NO-READING", "IGAS-DEMO-NO-READING", "Cảm biến iGAS chưa có số đo", true, null));

	private final FuelStationRepository stations;

	public FuelStationLookupService(FuelStationRepository stations) {
		this.stations = stations;
	}

	public FuelStationLookupResponse forActor(Actor actor) {
		actor.requireView();
		return new FuelStationLookupResponse(FuelStationActorResolver.BRANCH_CODE, new ActorSummary(actor.id(), actor.name()),
			actor.permissions(), REPRESENTATIVES, "local");
	}

	public List<FuelSensorOptionResponse> sensorOptions(Actor actor) {
		actor.requireView();
		Set<String> linked = Set.copyOf(stations.linkedSensorIds());
		return SENSORS.stream().filter(sensor -> !linked.contains(sensor.sensorExternalId()))
			.map(sensor -> new FuelSensorOptionResponse(sensor.sensorExternalId(), sensor.code(), sensor.name())).toList();
	}

	public static Optional<FuelRepresentativeResponse> representative(long id) {
		return REPRESENTATIVES.stream().filter(rep -> rep.employeeId() == id).findFirst();
	}

	public static Optional<Sensor> sensor(String externalId) {
		return SENSORS.stream().filter(sensor -> sensor.sensorExternalId().equals(externalId)).findFirst();
	}

	public record Sensor(String sensorExternalId, String code, String name, boolean online, BigDecimal heightCm) {
	}

}
