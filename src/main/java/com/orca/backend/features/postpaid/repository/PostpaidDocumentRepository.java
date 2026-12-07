package com.orca.backend.features.postpaid.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.dto.PostpaidDocumentDto;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;

/** Closing statements; {@code period_id} is null while the upload is temporary (D11, D23). */
@Repository
public class PostpaidDocumentRepository {

	private static final String METADATA = """
		SELECT id, owner_id, period_id, file_name, content_type, file_size, uploaded_at FROM postpaid_document
		""";

	private final JdbcClient jdbc;

	public PostpaidDocumentRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long insert(NewDocument document) {
		return PostpaidJdbcSupport.insert(jdbc.sql("""
			INSERT INTO postpaid_document (owner_id, period_id, file_name, content_type, file_size, content_bytes, uploaded_at)
			VALUES (:owner, NULL, :name, :type, :size, :content, :uploaded)
			""").param("owner", document.ownerId()).param("name", document.fileName()).param("type", document.contentType())
			.param("size", document.content().length).param("content", document.content())
			.param("uploaded", PostpaidJdbcSupport.databaseTime(document.uploadedAt())));
	}

	public Optional<DocumentRecord> findMetadata(long id) {
		return jdbc.sql(METADATA + "WHERE id = :id").param("id", id).query(PostpaidDocumentRepository::map).optional();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<DocumentRecord> lockMetadata(long id) {
		return jdbc.sql(METADATA + "WHERE id = :id FOR UPDATE").param("id", id).query(PostpaidDocumentRepository::map).optional();
	}

	public Optional<byte[]> readContent(long id) {
		return jdbc.sql("SELECT content_bytes FROM postpaid_document WHERE id = :id").param("id", id)
			.query((row, _) -> row.getBytes("content_bytes")).optional();
	}

	/** Documents of the period by {@code uploadedAt}, then {@code id}. */
	public List<DocumentRecord> findByPeriod(long periodId) {
		return jdbc.sql(METADATA + "WHERE period_id = :period ORDER BY uploaded_at, id").param("period", periodId)
			.query(PostpaidDocumentRepository::map).list();
	}

	/** Number of documents per closed period of the supplier. */
	public Map<Long, Integer> countByPeriod(long supplierId) {
		Map<Long, Integer> counts = new HashMap<>();
		jdbc.sql("""
			SELECT document.period_id, COUNT(*) AS document_count
			FROM postpaid_document document JOIN postpaid_period period ON period.id = document.period_id
			WHERE period.supplier_id = :supplier GROUP BY document.period_id
			""").param("supplier", supplierId)
			.query(row -> {
				counts.put(row.getLong("period_id"), row.getInt("document_count"));
			});
		return counts;
	}

	/** Attaches a temporary upload; false when it is already attached. */
	public boolean attach(long documentId, long periodId) {
		return jdbc.sql("UPDATE postpaid_document SET period_id = :period WHERE id = :id AND period_id IS NULL")
			.param("period", periodId).param("id", documentId).update() == 1;
	}

	public boolean delete(long id) {
		return jdbc.sql("DELETE FROM postpaid_document WHERE id = :id").param("id", id).update() == 1;
	}

	/** Removes temporary uploads older than {@code uploadedBefore}; attached documents are kept. */
	public int deleteTemporaryUploadedBefore(Instant uploadedBefore) {
		return jdbc.sql("DELETE FROM postpaid_document WHERE period_id IS NULL AND uploaded_at < :before")
			.param("before", PostpaidJdbcSupport.databaseTime(uploadedBefore)).update();
	}

	private static DocumentRecord map(ResultSet row, int rowNumber) throws SQLException {
		return new DocumentRecord(row.getLong("id"), row.getLong("owner_id"), PostpaidJdbcSupport.nullableLong(row, "period_id"),
			row.getString("file_name"), row.getString("content_type"), row.getLong("file_size"),
			PostpaidJdbcSupport.instant(row, "uploaded_at"));
	}

	public record NewDocument(long ownerId, String fileName, String contentType, byte[] content, Instant uploadedAt) {
	}

	public record DocumentRecord(long id, long ownerId, Long periodId, String fileName, String contentType, long size,
		Instant uploadedAt) {

		public boolean temporary() {
			return periodId == null;
		}

		public PostpaidDocumentDto toDto() {
			return new PostpaidDocumentDto(id, fileName, contentType, size, uploadedAt, PostpaidActorResolver.ref(ownerId),
				PostpaidApiContract.documentUrl(id));
		}
	}
}
