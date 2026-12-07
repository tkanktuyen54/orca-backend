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

import com.orca.backend.features.postpaid.dto.PaymentType;

@Repository
public class PostpaidPaymentRepository {

	private final JdbcClient jdbc;

	public PostpaidPaymentRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Payments of the period, newest {@code no} first (M7). */
	public List<PaymentRecord> findByPeriod(long periodId) {
		return jdbc.sql("SELECT * FROM postpaid_payment WHERE period_id = :period ORDER BY payment_no DESC")
			.param("period", periodId).query(PostpaidPaymentRepository::map).list();
	}

	public Optional<PaymentRecord> findById(long id) {
		return jdbc.sql("SELECT * FROM postpaid_payment WHERE id = :id").param("id", id).query(PostpaidPaymentRepository::map).optional();
	}

	/** Paid amount and payment count per period of the supplier. */
	public Map<Long, PaymentTotals> totalsByPeriod(long supplierId) {
		Map<Long, PaymentTotals> totals = new HashMap<>();
		jdbc.sql("""
			SELECT payment.period_id, SUM(payment.amount) AS paid_amount, COUNT(*) AS payment_count
			FROM postpaid_payment payment JOIN postpaid_period period ON period.id = payment.period_id
			WHERE period.supplier_id = :supplier GROUP BY payment.period_id
			""").param("supplier", supplierId)
			.query(row -> {
				totals.put(row.getLong("period_id"), new PaymentTotals(row.getLong("paid_amount"), row.getInt("payment_count")));
			});
		return totals;
	}

	public long insert(NewPayment payment) {
		return PostpaidJdbcSupport.insert(jdbc.sql("""
			INSERT INTO postpaid_payment (period_id, payment_no, payment_type, amount, paid_at, recorded_by, recorded_at)
			VALUES (:period, :no, :type, :amount, :paidAt, :recordedBy, :recordedAt)
			""").param("period", payment.periodId()).param("no", payment.no()).param("type", payment.type().value())
			.param("amount", payment.amount()).param("paidAt", PostpaidJdbcSupport.databaseTime(payment.paidAt()))
			.param("recordedBy", payment.recordedBy()).param("recordedAt", PostpaidJdbcSupport.databaseTime(payment.recordedAt())));
	}

	public boolean update(long id, PaymentUpdate update) {
		return jdbc.sql("""
			UPDATE postpaid_payment SET payment_type = :type, amount = :amount, paid_at = :paidAt, updated_by = :updatedBy,
			    updated_at = :updatedAt
			WHERE id = :id
			""").param("type", update.type().value()).param("amount", update.amount())
			.param("paidAt", PostpaidJdbcSupport.databaseTime(update.paidAt())).param("updatedBy", update.updatedBy())
			.param("updatedAt", PostpaidJdbcSupport.databaseTime(update.updatedAt())).param("id", id).update() == 1;
	}

	private static PaymentRecord map(ResultSet row, int rowNumber) throws SQLException {
		return new PaymentRecord(row.getLong("id"), row.getLong("period_id"), row.getInt("payment_no"),
			PaymentType.fromValue(row.getString("payment_type")), row.getLong("amount"), PostpaidJdbcSupport.instant(row, "paid_at"),
			row.getLong("recorded_by"), PostpaidJdbcSupport.instant(row, "recorded_at"),
			PostpaidJdbcSupport.nullableLong(row, "updated_by"),
			PostpaidJdbcSupport.instant(row, "updated_at"));
	}

	public record PaymentTotals(long paidAmount, int paymentCount) {
		public static final PaymentTotals NONE = new PaymentTotals(0, 0);
	}

	public record NewPayment(long periodId, int no, PaymentType type, long amount, Instant paidAt, long recordedBy,
		Instant recordedAt) {
	}

	public record PaymentUpdate(PaymentType type, long amount, Instant paidAt, long updatedBy, Instant updatedAt) {
	}

	public record PaymentRecord(long id, long periodId, int no, PaymentType type, long amount, Instant paidAt, long recordedBy,
		Instant recordedAt, Long updatedBy, Instant updatedAt) {
	}
}
