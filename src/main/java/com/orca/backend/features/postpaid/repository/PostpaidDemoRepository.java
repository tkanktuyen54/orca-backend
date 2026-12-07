package com.orca.backend.features.postpaid.repository;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Bulk operations of the demo seed and reset. Only touches {@code postpaid_*} tables. */
@Repository
public class PostpaidDemoRepository {

	/** Child tables first so foreign keys hold during the delete. */
	public static final List<String> TABLES = List.of("postpaid_notification", "postpaid_activity", "postpaid_payment",
		"postpaid_document", "postpaid_purchase_order", "postpaid_period", "postpaid_employee", "postpaid_supplier");

	private final JdbcClient jdbc;

	public PostpaidDemoRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long supplierCount() {
		return jdbc.sql("SELECT COUNT(*) FROM postpaid_supplier").query(Long.class).single();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void deleteAll() {
		TABLES.forEach(table -> jdbc.sql("DELETE FROM " + table).update());
	}
}
