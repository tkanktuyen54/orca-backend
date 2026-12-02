package com.orca.backend.features.fuelstation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class FuelDocumentRepository {

	public static final String IMAGE = "image";
	public static final String BAREM = "barem";
	private static final String METADATA = """
		SELECT id, owner_id, kind, original_name, media_type, OCTET_LENGTH(content_bytes) AS content_size,
		       content_hash, points_json, uploaded_at, expires_at
		FROM fuel_station_document WHERE id = :id
		""";

	private final JdbcClient jdbc;

	public FuelDocumentRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}
	public long insert(NewDocument document) {
		return FuelJdbcSupport.insert(jdbc.sql("""
			INSERT INTO fuel_station_document (owner_id, kind, original_name, media_type, content_bytes,
			    content_hash, points_json, uploaded_at, expires_at)
			VALUES (:owner, :kind, :name, :mediaType, :content, :hash, :points, :uploaded, :expires)
			""").param("owner", document.ownerId()).param("kind", document.kind()).param("name", document.originalName())
			.param("mediaType", document.mediaType()).param("content", document.bytes()).param("hash", document.contentHash())
			.param("points", document.pointsJson()).param("uploaded", FuelJdbcSupport.databaseTime(document.uploadedAt()))
			.param("expires", FuelJdbcSupport.databaseTime(document.expiresAt())));
	}
	public Optional<DocumentMetadata> findMetadata(long id) {
		return jdbc.sql(METADATA).param("id", id).query(FuelDocumentRepository::mapMetadata).optional();
	}
	public Optional<byte[]> readContent(long id) {
		return jdbc.sql("SELECT content_bytes FROM fuel_station_document WHERE id = :id")
			.param("id", id).query((row, _) -> row.getBytes("content_bytes")).optional();
	}
	public DocumentUsage findUsage(long id) {
		List<RequestReference> requests = jdbc.sql("""
			SELECT owner_id, status FROM fuel_station_request WHERE image_file_id = :id OR barem_file_id = :id
			""").param("id", id).query((row, _) -> new RequestReference(row.getString("owner_id"), row.getString("status"))).list();
		boolean official = jdbc.sql("""
			SELECT station.id FROM internal_fuel_station station
			LEFT JOIN fuel_station_request request ON request.id = station.source_request_id
			WHERE station.image_file_id = :id OR request.barem_file_id = :id LIMIT 1
			""").param("id", id).query(Long.class).optional().isPresent();
		return new DocumentUsage(requests, official);
	}
	private static DocumentMetadata mapMetadata(ResultSet row, int rowNumber) throws SQLException {
		return new DocumentMetadata(row.getLong("id"), row.getString("owner_id"), row.getString("kind"),
			row.getString("original_name"), row.getString("media_type"), row.getLong("content_size"),
			row.getString("content_hash"), row.getString("points_json"), FuelJdbcSupport.instant(row, "uploaded_at"),
			FuelJdbcSupport.instant(row, "expires_at"));
	}
	public record NewDocument(String ownerId, String kind, String originalName, String mediaType, byte[] bytes,
		String contentHash, String pointsJson, Instant uploadedAt, Instant expiresAt) {
	}
	public record DocumentMetadata(long id, String ownerId, String kind, String originalName, String mediaType,
		long size, String contentHash, String pointsJson, Instant uploadedAt, Instant expiresAt) {
	}
	public record RequestReference(String ownerId, String status) {
	}
	public record DocumentUsage(List<RequestReference> requests, boolean official) {
		public boolean referenced() {
			return official || !requests.isEmpty();
		}
	}
}
