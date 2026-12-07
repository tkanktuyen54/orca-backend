package com.orca.backend.features.postpaid.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.orca.backend.features.postpaid.dto.MutationAction;

@Repository
public class PostpaidActivityRepository {

	private final JdbcClient jdbc;

	public PostpaidActivityRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long insert(NewActivity activity) {
		return PostpaidJdbcSupport.insert(jdbc.sql("""
			INSERT INTO postpaid_activity (period_id, action_name, content, actor_id, occurred_at, start_date, end_date,
			    payment_no, amount)
			VALUES (:period, :action, :content, :actor, :occurred, :start, :end, :no, :amount)
			""").param("period", activity.periodId()).param("action", activity.action().value()).param("content", activity.content())
			.param("actor", activity.actorId()).param("occurred", PostpaidJdbcSupport.databaseTime(activity.occurredAt()))
			.param("start", activity.startDate()).param("end", activity.endDate()).param("no", activity.paymentNo())
			.param("amount", activity.amount()));
	}

	/** History of the period, newest first; equal instants fall back to {@code id} descending (K5). */
	public List<ActivityRecord> findByPeriod(long periodId) {
		return jdbc.sql("SELECT * FROM postpaid_activity WHERE period_id = :period ORDER BY occurred_at DESC, id DESC")
			.param("period", periodId).query(PostpaidActivityRepository::map).list();
	}

	private static ActivityRecord map(ResultSet row, int rowNumber) throws SQLException {
		return new ActivityRecord(row.getLong("id"), row.getLong("period_id"), MutationAction.fromValue(row.getString("action_name")),
			row.getString("content"), row.getLong("actor_id"), PostpaidJdbcSupport.instant(row, "occurred_at"),
			PostpaidJdbcSupport.date(row, "start_date"), PostpaidJdbcSupport.date(row, "end_date"),
			PostpaidJdbcSupport.nullableInt(row, "payment_no"), PostpaidJdbcSupport.nullableLong(row, "amount"));
	}

	public record NewActivity(long periodId, MutationAction action, String content, long actorId, Instant occurredAt,
		LocalDate startDate, LocalDate endDate, Integer paymentNo, Long amount) {
	}

	public record ActivityRecord(long id, long periodId, MutationAction action, String content, long actorId, Instant occurredAt,
		LocalDate startDate, LocalDate endDate, Integer paymentNo, Long amount) {
	}
}
