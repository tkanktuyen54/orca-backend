package com.orca.backend.features.fuelstation.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;

import com.orca.backend.features.fuelstation.dto.request.FuelStationListFilterRequest;
import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.service.FuelRequestPolicy;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver.Actor;

@Repository
public class FuelStationListRepository {

	private static final String STATIONS = " FROM internal_fuel_station";
	private static final String REQUESTS = " FROM fuel_station_request";
	private static final String PAGE = " ORDER BY updated_at DESC, id DESC LIMIT :limit OFFSET :offset";
	private static final LocalTime LAST_MICROSECOND = LocalTime.of(23, 59, 59, 999_999_000);
	private final JdbcClient jdbc;

	public FuelStationListRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long countStations(FuelStationListFilterRequest filters) {
		return count(STATIONS, stationCriteria(filters));
	}

	public List<StationListRecord> findStations(FuelStationListFilterRequest filters, int limit, long offset) {
		String select = """
			SELECT id, code, name, status, address, representative_id, image_file_id, current_liters,
			       capacity_liters, minimum_pump_liters, po_trigger_liters, created_at
			""";
		return statement(select + STATIONS, stationCriteria(filters), PAGE).param("limit", limit).param("offset", offset)
			.query(FuelStationListRepository::stationRecord).list();
	}

	public long countRequests(Actor actor, FuelStationListFilterRequest filters) {
		return count(REQUESTS, requestCriteria(actor, filters));
	}

	public long countPendingRequests(Actor actor) {
		actor.requireRequests();
		var criteria = new Criteria();
		criteria.add("status = :pending", "pending", FuelRequestPolicy.PENDING_APPROVAL);
		return count(REQUESTS, criteria);
	}

	public List<RequestListRecord> findRequests(Actor actor, FuelStationListFilterRequest filters, int limit, long offset) {
		String select = "SELECT id, owner_id, status, version, name, created_at, updated_at";
		return statement(select + REQUESTS, requestCriteria(actor, filters), PAGE).param("limit", limit).param("offset", offset)
			.query(FuelStationListRepository::requestRecord).list();
	}

	public List<Long> findPendingRequestTargets(Actor actor, FuelStationListFilterRequest filters, Set<Long> excludedIds, int limit) {
		actor.requireApprove();
		Criteria criteria = requestCriteria(actor, filters);
		criteria.add("status = :pending", "pending", FuelRequestPolicy.PENDING_APPROVAL);
		if (!excludedIds.isEmpty()) {
			criteria.add("id NOT IN (:excluded)", "excluded", excludedIds);
		}
		return statement("SELECT id" + REQUESTS, criteria, PAGE).param("limit", limit).param("offset", 0)
			.query(Long.class).list();
	}

	private Criteria stationCriteria(FuelStationListFilterRequest filters) {
		var criteria = new Criteria();
		if (filters == null) {
			return criteria;
		}
		String status = status(filters.status(), FuelStationRepository.STATES);
		criteria.add("status = :status", "status", status);
		criteria.add("(LOWER(code) LIKE :search ESCAPE '!' OR LOWER(name) LIKE :search ESCAPE '!')",
			"search", contains(filters.search()));
		if (filters.representativeId() != null && filters.representativeId() < 1) {
			throw FuelStationException.invalidParameter("representativeId", "The representative ID must be positive.");
		}
		criteria.add("representative_id = :representative", "representative", filters.representativeId());
		criteria.add("LOWER(address) LIKE :address ESCAPE '!'", "address", contains(filters.address()));
		criteria.add("current_liters = :current", "current", filters.currentFuelLiters());
		criteria.add("capacity_liters = :capacity", "capacity", filters.totalCapacityLiters());
		criteria.add("minimum_pump_liters = :minimum", "minimum", filters.minimumPumpThresholdLiters());
		criteria.add("po_trigger_liters = :po", "po", filters.poTriggerLiters());
		return criteria;
	}

	private Criteria requestCriteria(Actor actor, FuelStationListFilterRequest filters) {
		actor.requireRequests();
		var criteria = new Criteria();
		criteria.add("(status <> :draft OR owner_id IN (:viewerKeys))", "draft", FuelRequestPolicy.DRAFT);
		criteria.parameters.put("viewerKeys", actor.ownerKeys());
		String status = filters == null ? null : status(filters.status(), FuelRequestPolicy.STATES);
		if (status != null) {
			criteria.add("status = :status", "status", status);
		} else if (filters == null || !Boolean.TRUE.equals(filters.includeApproved())) {
			criteria.add("status <> :confirmed", "confirmed", FuelRequestPolicy.CONFIRMED);
		}
		if (filters == null) {
			return criteria;
		}
		String search = contains(filters.search());
		if (search != null) {
			criteria.add("(LOWER(CONCAT(:codePrefix, id)) LIKE :search ESCAPE '!' OR LOWER(name) LIKE :search ESCAPE '!')",
				"search", search);
			criteria.parameters.put("codePrefix", FuelRequestPolicy.REQUEST_CODE_PREFIX);
		}
		criteria.add("owner_id IN (:creator)", "creator", creatorKeys(filters.createdById()));
		criteria.add("created_at >= :from", "from", filters.createdFrom() == null ? null : filters.createdFrom().atStartOfDay());
		if (filters.createdTo() != null) {
			if (filters.createdFrom() != null && filters.createdFrom().isAfter(filters.createdTo())) {
				throw FuelStationException.invalidParameter("createdTo", "The end date must be on or after the start date.");
			}
			criteria.add("created_at <= :to", "to", filters.createdTo().atTime(LAST_MICROSECOND));
		}
		return criteria;
	}

	private long count(String table, Criteria criteria) {
		return statement("SELECT COUNT(*)" + table, criteria, "").query(Long.class).single();
	}

	private StatementSpec statement(String select, Criteria criteria, String suffix) {
		String where = criteria.predicates.isEmpty() ? "" : " WHERE " + String.join(" AND ", criteria.predicates);
		return jdbc.sql(select + where + suffix).params(criteria.parameters);
	}

	private static List<String> creatorKeys(String filter) {
		if (filter == null || filter.isBlank()) {
			return null;
		}
		try {
			long id = Long.parseLong(filter.strip());
			if (id > 0) {
				String key = Long.toString(id);
				return FuelStationActorResolver.findActor(key).map(Actor::ownerKeys).orElse(List.of(key));
			}
		} catch (NumberFormatException ignored) {
			// Return the same validation error for malformed and nonpositive IDs.
		}
		throw FuelStationException.invalidParameter("createdById", "The creator ID must be a positive integer.");
	}

	private static String status(String value, List<String> allowed) {
		if (value == null || value.isBlank()) {
			return null;
		}
		if (!allowed.contains(value)) {
			throw FuelStationException.invalidParameter("status", "The status is invalid for this list.");
		}
		return value;
	}

	private static String contains(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return "%" + value.strip().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%")
			.replace("_", "!_") + "%";
	}

	private static StationListRecord stationRecord(ResultSet row, int rowNumber) throws SQLException {
		return new StationListRecord(row.getLong("id"), row.getString("code"), row.getString("name"), row.getString("status"),
			row.getString("address"), row.getLong("representative_id"), row.getObject("image_file_id", Long.class),
			row.getBigDecimal("current_liters"), row.getBigDecimal("capacity_liters"), row.getBigDecimal("minimum_pump_liters"),
			row.getBigDecimal("po_trigger_liters"), FuelJdbcSupport.instant(row, "created_at"));
	}

	private static RequestListRecord requestRecord(ResultSet row, int rowNumber) throws SQLException {
		return new RequestListRecord(row.getLong("id"), row.getString("owner_id"), row.getString("name"),
			row.getString("status"), row.getInt("version"), FuelJdbcSupport.instant(row, "created_at"),
			FuelJdbcSupport.instant(row, "updated_at"));
	}

	public record StationListRecord(long id, String code, String name, String status, String address, long representativeId,
		Long imageFileId, BigDecimal currentFuelLiters, BigDecimal totalCapacityLiters, BigDecimal minimumPumpThresholdLiters,
		BigDecimal poTriggerLiters, Instant createdAtUtc) {
	}

	public record RequestListRecord(long id, String ownerId, String name, String status, int version,
		Instant createdAtUtc, Instant updatedAtUtc) {
	}

	private static class Criteria {
		private final List<String> predicates = new ArrayList<>();
		private final Map<String, Object> parameters = new LinkedHashMap<>();

		private void add(String predicate, String parameter, Object value) {
			if (value != null) {
				predicates.add(predicate);
				parameters.put(parameter, value);
			}
		}
	}
}
