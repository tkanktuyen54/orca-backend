package com.orca.backend.features.fuelstation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.fuelstation.dto.response.FuelStationRevisionResponse;

@Repository
public class FuelStationRequestRepository {

	private final JdbcClient jdbc;

	public FuelStationRequestRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<RequestRecord> findById(long id) {
		return jdbc.sql("SELECT * FROM fuel_station_request WHERE id = :id")
			.param("id", id).query(FuelStationRequestRepository::mapRequest).optional();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<RequestRecord> lockById(long id) {
		return jdbc.sql("SELECT * FROM fuel_station_request WHERE id = :id FOR UPDATE")
			.param("id", id).query(FuelStationRequestRepository::mapRequest).optional();
	}

	public long insert(String ownerId, RequestState state, Instant now) {
		return FuelJdbcSupport.insert(bindState(jdbc.sql("""
			INSERT INTO fuel_station_request (owner_id, status, version, name, proposal_json, image_file_id,
			    barem_file_id, latest_revision_id, latest_revision_hash, official_station_id, reason, created_at, updated_at)
			VALUES (:owner, :status, :version, :name, :proposal, :image, :barem, :revision, :hash, :station, :reason,
			    :now, :now)
			"""), state).param("owner", ownerId).param("now", FuelJdbcSupport.databaseTime(now)));
	}

	public boolean update(long id, int expectedVersion, RequestState state, Instant now) {
		return bindState(jdbc.sql("""
			UPDATE fuel_station_request
			SET status = :status, version = :version, name = :name, proposal_json = :proposal, image_file_id = :image,
			    barem_file_id = :barem, latest_revision_id = :revision, latest_revision_hash = :hash,
			    official_station_id = :station, reason = :reason, updated_at = :now
			WHERE id = :id AND version = :expected
			"""), state).param("id", id).param("expected", expectedVersion)
			.param("now", FuelJdbcSupport.databaseTime(now)).update() == 1;
	}

	public boolean delete(long id, int expectedVersion) {
		return jdbc.sql("DELETE FROM fuel_station_request WHERE id = :id AND version = :expected")
			.param("id", id).param("expected", expectedVersion).update() == 1;
	}

	/** Removes the submitted revisions and activity of a request deleted by its owner. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void deleteHistory(long requestId) {
		jdbc.sql("DELETE FROM fuel_station_revision WHERE request_id = :id").param("id", requestId).update();
		jdbc.sql("DELETE FROM fuel_station_activity WHERE request_id = :id").param("id", requestId).update();
	}

	public Optional<SubmittedRevision> findRevision(long requestId, long revisionId) {
		return jdbc.sql("SELECT * FROM fuel_station_revision WHERE id = :id AND request_id = :request")
			.param("id", revisionId).param("request", requestId)
			.query((row, _) -> new SubmittedRevision(new FuelStationRevisionResponse(row.getLong("id"), row.getInt("revision_no"),
				row.getString("revision_hash"), FuelJdbcSupport.instant(row, "submitted_at")), row.getString("proposal_json")))
			.optional();
	}

	// Call after taking the request lock to serialize revision numbers per request.
	@Transactional(propagation = Propagation.MANDATORY)
	public FuelStationRevisionResponse appendRevision(long requestId, String proposalJson, String hash, Instant submittedAt) {
		int number = jdbc.sql("""
			SELECT revision_no FROM fuel_station_revision WHERE request_id = :id ORDER BY revision_no DESC LIMIT 1 FOR UPDATE
			""").param("id", requestId).query(Integer.class).optional().orElse(0) + 1;
		long id = FuelJdbcSupport.insert(jdbc.sql("""
			INSERT INTO fuel_station_revision (request_id, revision_no, proposal_json, revision_hash, submitted_at)
			VALUES (:request, :number, :proposal, :hash, :submitted)
			""").param("request", requestId).param("number", number).param("proposal", proposalJson)
			.param("hash", hash).param("submitted", FuelJdbcSupport.databaseTime(submittedAt)));
		return new FuelStationRevisionResponse(id, number, hash, submittedAt);
	}

	public void appendActivity(long requestId, String actorId, String action, String status, String reason, Instant now) {
		jdbc.sql("""
			INSERT INTO fuel_station_activity (request_id, actor_id, action_name, status, reason, occurred_at)
			VALUES (:request, :actor, :action, :status, :reason, :now)
			""").param("request", requestId).param("actor", actorId).param("action", action)
			.param("status", status).param("reason", reason).param("now", FuelJdbcSupport.databaseTime(now)).update();
	}

	public List<ActivityRecord> findActivities(long requestId) {
		return jdbc.sql("""
			SELECT * FROM fuel_station_activity WHERE request_id = :id ORDER BY occurred_at DESC, id DESC
			""").param("id", requestId).query((row, _) -> new ActivityRecord(row.getString("actor_id"),
			row.getString("action_name"), row.getString("status"), row.getString("reason"),
			FuelJdbcSupport.instant(row, "occurred_at"))).list();
	}

	private static StatementSpec bindState(StatementSpec statement, RequestState state) {
		return statement.param("status", state.status()).param("version", state.version()).param("name", state.name())
			.param("proposal", state.proposalJson()).param("image", state.imageFileId()).param("barem", state.baremFileId())
			.param("revision", state.latestRevisionId()).param("hash", state.latestRevisionHash())
			.param("station", state.officialStationId()).param("reason", state.reason());
	}

	private static RequestRecord mapRequest(ResultSet row, int rowNumber) throws SQLException {
		var state = new RequestState(row.getString("status"), row.getInt("version"), row.getString("name"),
			row.getString("proposal_json"), row.getObject("image_file_id", Long.class),
			row.getObject("barem_file_id", Long.class), row.getObject("latest_revision_id", Long.class),
			row.getString("latest_revision_hash"), row.getObject("official_station_id", Long.class), row.getString("reason"));
		return new RequestRecord(row.getLong("id"), row.getString("owner_id"), state,
			FuelJdbcSupport.instant(row, "created_at"), FuelJdbcSupport.instant(row, "updated_at"));
	}

	public record RequestState(String status, int version, String name, String proposalJson, Long imageFileId,
		Long baremFileId, Long latestRevisionId, String latestRevisionHash, Long officialStationId, String reason) {
	}

	public record RequestRecord(long id, String ownerId, RequestState state, Instant createdAt, Instant updatedAt) {
	}

	public record SubmittedRevision(FuelStationRevisionResponse revision, String proposalJson) {
	}

	public record ActivityRecord(String actorId, String action, String status, String reason, Instant occurredAt) {
	}
}
