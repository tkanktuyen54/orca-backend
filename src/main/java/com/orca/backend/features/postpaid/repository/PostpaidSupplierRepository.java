package com.orca.backend.features.postpaid.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.postpaid.dto.PaymentTermBasis;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidSupplierRefDto;

/** Supplier master data and the per-supplier {@code ledger_version}. Seam for the ERP supplier source (D7). */
@Repository
public class PostpaidSupplierRepository {

	public static final String TYPE_PURCHASE = "purchase";
	public static final String TYPE_EXTERNAL_SUPPLY = "external-supply";
	public static final String METHOD_POSTPAID = "postpaid";
	public static final String METHOD_PREPAID = "prepaid";

	private final JdbcClient jdbc;

	public PostpaidSupplierRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Postpaid suppliers of the flow, in ID order; the caller sorts by name with the {@code vi-VN} collator (K10). */
	public List<SupplierRecord> findAll(PostpaidFlow flow) {
		return jdbc.sql("""
			SELECT * FROM postpaid_supplier WHERE supplier_type = :type AND payment_method = :method ORDER BY id
			""").param("type", supplierType(flow)).param("method", METHOD_POSTPAID)
			.query(PostpaidSupplierRepository::map).list();
	}

	/** Supplier of the flow; suppliers of another flow or payment method are treated as missing. */
	public Optional<SupplierRecord> findById(long id, PostpaidFlow flow) {
		return jdbc.sql("""
			SELECT * FROM postpaid_supplier WHERE id = :id AND supplier_type = :type AND payment_method = :method
			""").param("id", id).param("type", supplierType(flow)).param("method", METHOD_POSTPAID)
			.query(PostpaidSupplierRepository::map).optional();
	}

	/** Row lock that serialises closings and re-closings of one supplier. */
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<SupplierRecord> lockById(long id, PostpaidFlow flow) {
		return jdbc.sql("""
			SELECT * FROM postpaid_supplier WHERE id = :id AND supplier_type = :type AND payment_method = :method FOR UPDATE
			""").param("id", id).param("type", supplierType(flow)).param("method", METHOD_POSTPAID)
			.query(PostpaidSupplierRepository::map).optional();
	}

	/** Increments {@code ledger_version} when it still equals {@code expectedVersion}; false means a concurrent change. */
	public boolean bumpLedgerVersion(long id, int expectedVersion) {
		return jdbc.sql("""
			UPDATE postpaid_supplier SET ledger_version = ledger_version + 1 WHERE id = :id AND ledger_version = :expected
			""").param("id", id).param("expected", expectedVersion).update() == 1;
	}

	public void insert(SupplierRecord supplier) {
		jdbc.sql("""
			INSERT INTO postpaid_supplier (id, code, name, branch_code, supplier_type, payment_method, deposit_amount,
			    payment_term_basis, payment_term_days, ledger_version)
			VALUES (:id, :code, :name, :branch, :type, :method, :deposit, :basis, :days, :version)
			""").param("id", supplier.id()).param("code", supplier.code()).param("name", supplier.name())
			.param("branch", supplier.branchCode()).param("type", supplier.supplierType()).param("method", supplier.paymentMethod())
			.param("deposit", supplier.depositAmount())
			.param("basis", supplier.paymentTermBasis() == null ? null : supplier.paymentTermBasis().value())
			.param("days", supplier.paymentTermDays()).param("version", supplier.ledgerVersion()).update();
	}

	private static String supplierType(PostpaidFlow flow) {
		return switch (flow) {
			case PURCHASE -> TYPE_PURCHASE;
		};
	}

	private static SupplierRecord map(ResultSet row, int rowNumber) throws SQLException {
		String basis = row.getString("payment_term_basis");
		return new SupplierRecord(row.getLong("id"), row.getString("code"), row.getString("name"), row.getString("branch_code"),
			row.getString("supplier_type"), row.getString("payment_method"), PostpaidJdbcSupport.nullableLong(row, "deposit_amount"),
			basis == null ? null : PaymentTermBasis.fromValue(basis), PostpaidJdbcSupport.nullableInt(row, "payment_term_days"),
			row.getInt("ledger_version"));
	}

	public record SupplierRecord(long id, String code, String name, String branchCode, String supplierType, String paymentMethod,
		Long depositAmount, PaymentTermBasis paymentTermBasis, Integer paymentTermDays, int ledgerVersion) {

		public boolean hasDeposit() {
			return depositAmount != null;
		}

		public PostpaidSupplierRefDto ref() {
			return new PostpaidSupplierRefDto(id, code, name, hasDeposit(), depositAmount, paymentTermBasis,
				paymentTermDays == null ? 0 : paymentTermDays);
		}
	}
}
