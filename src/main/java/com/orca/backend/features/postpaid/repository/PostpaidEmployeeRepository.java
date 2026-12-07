package com.orca.backend.features.postpaid.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Demo employees responsible for purchase orders. Seam for the ERP employee source (D7). */
@Repository
public class PostpaidEmployeeRepository {

	private final JdbcClient jdbc;

	public PostpaidEmployeeRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(EmployeeRecord employee) {
		jdbc.sql("INSERT INTO postpaid_employee (id, code, full_name, avatar_url) VALUES (:id, :code, :name, :avatar)")
			.param("id", employee.id()).param("code", employee.code()).param("name", employee.fullName())
			.param("avatar", employee.avatarUrl()).update();
	}

	public record EmployeeRecord(long id, String code, String fullName, String avatarUrl) {
	}
}
