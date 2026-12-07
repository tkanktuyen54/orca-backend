package com.orca.backend.features.postpaid.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.PaymentTermBasis;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;

/** Closed periods. The open period is never stored; the ledger builds it on read (M5). */
@Repository
public class PostpaidPeriodRepository {

	private final JdbcClient jdbc;

	public PostpaidPeriodRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Closed periods of the supplier by {@code startDate}, then {@code id}. */
	public List<PeriodRecord> findBySupplier(long supplierId) {
		return jdbc.sql("SELECT * FROM postpaid_period WHERE supplier_id = :supplier ORDER BY start_date, id")
			.param("supplier", supplierId).query(PostpaidPeriodRepository::map).list();
	}

	public Optional<PeriodRecord> findById(long id) {
		return jdbc.sql("SELECT * FROM postpaid_period WHERE id = :id").param("id", id).query(PostpaidPeriodRepository::map).optional();
	}

	/** Row lock for re-closing and payments of one period. */
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<PeriodRecord> lockById(long id) {
		return jdbc.sql("SELECT * FROM postpaid_period WHERE id = :id FOR UPDATE").param("id", id)
			.query(PostpaidPeriodRepository::map).optional();
	}

	/** New closed period with {@code version = 1}. */
	public long insert(NewPeriod period) {
		return PostpaidJdbcSupport.insert(jdbc.sql("""
			INSERT INTO postpaid_period (supplier_id, flow, start_date, end_date, period_month, total_amount, due_date,
			    payment_term_basis, payment_term_days, invoice_date, closed_by, closed_at, version)
			VALUES (:supplier, :flow, :start, :end, :month, :total, :due, :basis, :days, :invoice, :closedBy, :closedAt, 1)
			""").param("supplier", period.supplierId()).param("flow", period.flow().value()).param("start", period.startDate())
			.param("end", period.endDate()).param("month", YearMonth.from(period.endDate()).toString())
			.param("total", period.totalAmount()).param("due", period.dueDate()).param("basis", period.paymentTermBasis().value())
			.param("days", period.paymentTermDays()).param("invoice", period.invoiceDate()).param("closedBy", period.closedBy())
			.param("closedAt", PostpaidJdbcSupport.databaseTime(period.closedAt())));
	}

	/**
	 * Re-closing: replaces the end date, total and due terms, sets {@code updatedBy/At} and increments {@code version} when it
	 * still equals {@code expectedVersion}. {@code closedAt} and {@code closedBy} never change.
	 */
	public boolean update(long id, int expectedVersion, ClosingUpdate update) {
		return jdbc.sql("""
			UPDATE postpaid_period
			SET end_date = :end, period_month = :month, total_amount = :total, due_date = :due, payment_term_basis = :basis,
			    payment_term_days = :days, invoice_date = :invoice, updated_by = :updatedBy, updated_at = :updatedAt,
			    version = version + 1
			WHERE id = :id AND version = :expected
			""").param("end", update.endDate()).param("month", YearMonth.from(update.endDate()).toString())
			.param("total", update.totalAmount()).param("due", update.dueDate()).param("basis", update.paymentTermBasis().value())
			.param("days", update.paymentTermDays()).param("invoice", update.invoiceDate()).param("updatedBy", update.updatedBy())
			.param("updatedAt", PostpaidJdbcSupport.databaseTime(update.updatedAt())).param("id", id)
			.param("expected", expectedVersion).update() == 1;
	}

	/** Payment changes only increment {@code version}; they leave {@code updatedBy/At} of the closing alone. */
	public boolean bumpVersion(long id, int expectedVersion) {
		return jdbc.sql("UPDATE postpaid_period SET version = version + 1 WHERE id = :id AND version = :expected")
			.param("id", id).param("expected", expectedVersion).update() == 1;
	}

	private static PeriodRecord map(ResultSet row, int rowNumber) throws SQLException {
		return new PeriodRecord(row.getLong("id"), row.getLong("supplier_id"), PostpaidFlow.fromValue(row.getString("flow")),
			PostpaidJdbcSupport.date(row, "start_date"), PostpaidJdbcSupport.date(row, "end_date"),
			YearMonth.parse(row.getString("period_month")), row.getLong("total_amount"), PostpaidJdbcSupport.date(row, "due_date"),
			PaymentTermBasis.fromValue(row.getString("payment_term_basis")), row.getInt("payment_term_days"),
			PostpaidJdbcSupport.date(row, "invoice_date"), row.getLong("closed_by"), PostpaidJdbcSupport.instant(row, "closed_at"),
			PostpaidJdbcSupport.nullableLong(row, "updated_by"), PostpaidJdbcSupport.instant(row, "updated_at"), row.getInt("version"));
	}

	public record NewPeriod(long supplierId, PostpaidFlow flow, LocalDate startDate, LocalDate endDate, long totalAmount,
		LocalDate dueDate, PaymentTermBasis paymentTermBasis, int paymentTermDays, LocalDate invoiceDate, long closedBy,
		Instant closedAt) {
	}

	public record ClosingUpdate(LocalDate endDate, long totalAmount, LocalDate dueDate, PaymentTermBasis paymentTermBasis,
		int paymentTermDays, LocalDate invoiceDate, long updatedBy, Instant updatedAt) {
	}

	public record PeriodRecord(long id, long supplierId, PostpaidFlow flow, LocalDate startDate, LocalDate endDate, YearMonth month,
		long totalAmount, LocalDate dueDate, PaymentTermBasis paymentTermBasis, int paymentTermDays, LocalDate invoiceDate,
		long closedBy, Instant closedAt, Long updatedBy, Instant updatedAt, int version) {
	}
}
