package com.orca.backend.features.fuelstation.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;

@Repository
public class FuelStationRepository {

	public static final String INACTIVE = "inactive";
	public static final String ACTIVE = "active";
	public static final List<String> STATES = List.of(INACTIVE, ACTIVE);

	private final JdbcClient jdbc;

	public FuelStationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<StationRecord> findById(long id) {
		return jdbc.sql("SELECT * FROM internal_fuel_station WHERE id = :id").param("id", id)
			.query((row, _) -> new StationRecord(row.getLong("id"), new StationSnapshot(row.getLong("source_request_id"),
				row.getString("code"), row.getString("status"), row.getString("name"), row.getString("address"),
				row.getLong("representative_id"), row.getObject("image_file_id", Long.class), row.getString("sensor_external_id"),
				row.getBigDecimal("capacity_liters"), row.getBigDecimal("current_liters"), row.getBigDecimal("minimum_pump_liters"),
				row.getBigDecimal("po_trigger_liters"), row.getString("proposal_json")), FuelJdbcSupport.instant(row, "created_at"),
				FuelJdbcSupport.instant(row, "updated_at")))
			.optional();
	}

	public boolean isSensorLinked(String externalSensorId) {
		return jdbc.sql("SELECT id FROM internal_fuel_station WHERE sensor_external_id = :sensor")
			.param("sensor", externalSensorId).query(Long.class).optional().isPresent();
	}

	/** Barem points of the official station linked to a sensor; empty when the sensor is unlinked. */
	public Optional<LinkedBarem> findLinkedBarem(String sensorExternalId) {
		return jdbc.sql("""
			SELECT station.id AS station_id, document.points_json
			FROM internal_fuel_station station
			LEFT JOIN fuel_station_request request ON request.id = station.source_request_id
			LEFT JOIN fuel_station_document document ON document.id = request.barem_file_id
			WHERE station.sensor_external_id = :sensor
			""").param("sensor", sensorExternalId)
			.query((row, _) -> new LinkedBarem(row.getLong("station_id"), row.getString("points_json"))).optional();
	}

	public List<String> linkedSensorIds() {
		return jdbc.sql("SELECT sensor_external_id FROM internal_fuel_station").query(String.class).list();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public String nextCode() {
		String branch = FuelStationActorResolver.BRANCH_CODE;
		jdbc.sql("UPDATE fuel_station_code_sequence SET `last_value` = `last_value` + 1 WHERE branch_code = :branch")
			.param("branch", branch).update();
		int next = jdbc.sql("SELECT `last_value` FROM fuel_station_code_sequence WHERE branch_code = :branch")
			.param("branch", branch).query(Integer.class).single();
		return String.format(Locale.ROOT, "CD-%s-%02d", branch, next);
	}

	public long insert(StationSnapshot snapshot, Instant now) {
		return FuelJdbcSupport.insert(jdbc.sql("""
			INSERT INTO internal_fuel_station (source_request_id, code, status, name, address, representative_id,
			    image_file_id, sensor_external_id, capacity_liters, current_liters, minimum_pump_liters, po_trigger_liters,
			    proposal_json, created_at, updated_at)
			VALUES (:source, :code, :status, :name, :address, :representative, :image, :sensor, :capacity, :current,
			    :minimum, :po, :proposal, :now, :now)
			""").param("source", snapshot.sourceRequestId()).param("code", snapshot.code()).param("status", snapshot.status())
			.param("name", snapshot.name()).param("address", snapshot.address()).param("representative", snapshot.representativeId())
			.param("image", snapshot.imageFileId()).param("sensor", snapshot.sensorExternalId())
			.param("capacity", snapshot.capacityLiters())
			.param("current", snapshot.currentFuelLiters()).param("minimum", snapshot.minimumPumpThresholdLiters())
			.param("po", snapshot.poTriggerLiters()).param("proposal", snapshot.proposalJson())
			.param("now", FuelJdbcSupport.databaseTime(now)));
	}

	public record StationSnapshot(long sourceRequestId, String code, String status, String name, String address,
		long representativeId, Long imageFileId, String sensorExternalId, BigDecimal capacityLiters,
		BigDecimal currentFuelLiters, BigDecimal minimumPumpThresholdLiters, BigDecimal poTriggerLiters,
		String proposalJson) {
	}

	public record StationRecord(long id, StationSnapshot snapshot, Instant createdAt, Instant updatedAt) {
	}

	public record LinkedBarem(long stationId, String pointsJson) {
	}
}
