package com.orca.backend.features.postpaid.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.orca.backend.features.postpaid.dto.PostpaidPurchaseOrderDto;
import com.orca.backend.features.postpaid.dto.PostpaidResponsibleDto;

/** Fuel purchase orders with their period assignment ({@code period_id} is null while unclosed). Seam for ERP POs (D7). */
@Repository
public class PostpaidPurchaseOrderRepository {

	private static final String SELECT = """
		SELECT po.id, po.supplier_id, po.code, po.ordered_at, po.amount, po.period_id, po.responsible_id,
		       employee.code AS responsible_code, employee.full_name AS responsible_name, employee.avatar_url
		FROM postpaid_purchase_order po
		JOIN postpaid_employee employee ON employee.id = po.responsible_id
		""";

	private final JdbcClient jdbc;

	public PostpaidPurchaseOrderRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Orders of a closed period, by {@code orderedAt} then {@code code}. */
	public List<PurchaseOrderRecord> findByPeriod(long periodId) {
		return jdbc.sql(SELECT + "WHERE po.period_id = :period ORDER BY po.ordered_at, po.code")
			.param("period", periodId).query(PostpaidPurchaseOrderRepository::map).list();
	}

	/** Unclosed orders with {@code from <= orderedAt < toExclusive}, by {@code orderedAt} then {@code code}. */
	public List<PurchaseOrderRecord> findUnclosed(long supplierId, Instant from, Instant toExclusive) {
		return jdbc.sql(SELECT + """
			WHERE po.supplier_id = :supplier AND po.period_id IS NULL AND po.ordered_at >= :from AND po.ordered_at < :to
			ORDER BY po.ordered_at, po.code
			""").param("supplier", supplierId).param("from", PostpaidJdbcSupport.databaseTime(from))
			.param("to", PostpaidJdbcSupport.databaseTime(toExclusive)).query(PostpaidPurchaseOrderRepository::map).list();
	}

	/** Number of orders per closed period of the supplier. */
	public Map<Long, Integer> countByPeriod(long supplierId) {
		Map<Long, Integer> counts = new HashMap<>();
		jdbc.sql("""
			SELECT period_id, COUNT(*) AS order_count FROM postpaid_purchase_order
			WHERE supplier_id = :supplier AND period_id IS NOT NULL GROUP BY period_id
			""").param("supplier", supplierId)
			.query(row -> {
				counts.put(row.getLong("period_id"), row.getInt("order_count"));
			});
		return counts;
	}

	public Optional<Instant> earliestOrderedAt(long supplierId) {
		return earliest("SELECT MIN(ordered_at) AS first_at FROM postpaid_purchase_order WHERE supplier_id = :supplier", supplierId);
	}

	public Optional<Instant> earliestUnclosedOrderedAt(long supplierId) {
		return earliest("""
			SELECT MIN(ordered_at) AS first_at FROM postpaid_purchase_order WHERE supplier_id = :supplier AND period_id IS NULL
			""", supplierId);
	}

	public long insert(NewPurchaseOrder order) {
		return PostpaidJdbcSupport.insert(jdbc.sql("""
			INSERT INTO postpaid_purchase_order (supplier_id, code, ordered_at, responsible_id, amount, period_id)
			VALUES (:supplier, :code, :ordered, :responsible, :amount, NULL)
			""").param("supplier", order.supplierId()).param("code", order.code())
			.param("ordered", PostpaidJdbcSupport.databaseTime(order.orderedAt())).param("responsible", order.responsibleId())
			.param("amount", order.amount()));
	}

	/** Assigns unclosed orders to a period; returns how many rows changed. */
	public int assign(long periodId, Collection<Long> orderIds) {
		if (orderIds.isEmpty()) {
			return 0;
		}
		return jdbc.sql("UPDATE postpaid_purchase_order SET period_id = :period WHERE id IN (:ids) AND period_id IS NULL")
			.param("period", periodId).param("ids", List.copyOf(orderIds)).update();
	}

	/** Returns the period's orders placed at or after {@code from} to the open period, for a shortened re-closing (D8). */
	public int releaseFrom(long periodId, Instant from) {
		return jdbc.sql("UPDATE postpaid_purchase_order SET period_id = NULL WHERE period_id = :period AND ordered_at >= :from")
			.param("period", periodId).param("from", PostpaidJdbcSupport.databaseTime(from)).update();
	}

	private Optional<Instant> earliest(String sql, long supplierId) {
		return jdbc.sql(sql).param("supplier", supplierId)
			.query((row, _) -> Optional.ofNullable(PostpaidJdbcSupport.instant(row, "first_at"))).single();
	}

	private static PurchaseOrderRecord map(ResultSet row, int rowNumber) throws SQLException {
		return new PurchaseOrderRecord(row.getLong("id"), row.getLong("supplier_id"), row.getString("code"),
			PostpaidJdbcSupport.instant(row, "ordered_at"), row.getLong("amount"), PostpaidJdbcSupport.nullableLong(row, "period_id"),
			new PostpaidResponsibleDto(row.getLong("responsible_id"), row.getString("responsible_code"),
				row.getString("responsible_name"), row.getString("avatar_url")));
	}

	public record NewPurchaseOrder(long supplierId, String code, Instant orderedAt, long responsibleId, long amount) {
	}

	public record PurchaseOrderRecord(long id, long supplierId, String code, Instant orderedAt, long amount, Long periodId,
		PostpaidResponsibleDto responsible) {

		public PostpaidPurchaseOrderDto toDto() {
			return new PostpaidPurchaseOrderDto(id, code, orderedAt, responsible, amount);
		}
	}
}
