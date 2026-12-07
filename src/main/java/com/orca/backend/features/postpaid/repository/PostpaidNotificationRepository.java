package com.orca.backend.features.postpaid.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.orca.backend.features.postpaid.dto.MutationAction;

@Repository
public class PostpaidNotificationRepository {

	private final JdbcClient jdbc;

	public PostpaidNotificationRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long insert(NewNotification notification) {
		return PostpaidJdbcSupport.insert(jdbc.sql("""
			INSERT INTO postpaid_notification (recipient_id, action_name, content, supplier_id, period_id, actor_id, is_read,
			    created_at)
			VALUES (:recipient, :action, :content, :supplier, :period, :actor, FALSE, :created)
			""").param("recipient", notification.recipientId()).param("action", notification.action().value())
			.param("content", notification.content()).param("supplier", notification.supplierId())
			.param("period", notification.periodId()).param("actor", notification.actorId())
			.param("created", PostpaidJdbcSupport.databaseTime(notification.createdAt())));
	}

	/** Inbox of the recipient, newest first; equal instants fall back to {@code id} descending (K5). */
	public List<NotificationRecord> findByRecipient(long recipientId, boolean unreadOnly, int limit) {
		return jdbc.sql("""
			SELECT * FROM postpaid_notification WHERE recipient_id = :recipient AND (:unreadOnly = FALSE OR is_read = FALSE)
			ORDER BY created_at DESC, id DESC LIMIT :limit
			""").param("recipient", recipientId).param("unreadOnly", unreadOnly).param("limit", limit)
			.query(PostpaidNotificationRepository::map).list();
	}

	public long countUnread(long recipientId) {
		return jdbc.sql("SELECT COUNT(*) FROM postpaid_notification WHERE recipient_id = :recipient AND is_read = FALSE")
			.param("recipient", recipientId).query(Long.class).single();
	}

	public int markAllRead() {
		return jdbc.sql("UPDATE postpaid_notification SET is_read = TRUE WHERE is_read = FALSE").update();
	}

	private static NotificationRecord map(ResultSet row, int rowNumber) throws SQLException {
		return new NotificationRecord(row.getLong("id"), row.getLong("recipient_id"),
			MutationAction.fromValue(row.getString("action_name")), row.getString("content"), row.getLong("supplier_id"),
			row.getLong("period_id"), row.getLong("actor_id"), row.getBoolean("is_read"), PostpaidJdbcSupport.instant(row, "created_at"));
	}

	public record NewNotification(long recipientId, MutationAction action, String content, long supplierId, long periodId,
		long actorId, Instant createdAt) {
	}

	public record NotificationRecord(long id, long recipientId, MutationAction action, String content, long supplierId,
		long periodId, long actorId, boolean isRead, Instant createdAt) {
	}
}
