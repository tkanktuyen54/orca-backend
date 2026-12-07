package com.orca.backend.features.postpaid;

import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Isolated datasource for postpaid tests: a private in-memory H2 database per test class, or the throwaway MySQL database in
 * {@code ORCA_POSTPAID_TEST_MYSQL_URL} (with {@code ORCA_POSTPAID_TEST_MYSQL_USER} and {@code ORCA_POSTPAID_TEST_MYSQL_PASSWORD})
 * on the acceptance stack. Demo reset deletes every {@code postpaid_*} row, so never point it at a development database (K6).
 */
public final class PostpaidTestDatabase {

	private PostpaidTestDatabase() {
	}

	public static void register(DynamicPropertyRegistry registry, String name) {
		register(registry, name, "");
	}

	/** {@code h2Settings} are appended to the H2 URL, for example {@code ";LOCK_TIMEOUT=10000"}; MySQL ignores them. */
	public static void register(DynamicPropertyRegistry registry, String name, String h2Settings) {
		String mysqlUrl = System.getenv("ORCA_POSTPAID_TEST_MYSQL_URL");
		if (mysqlUrl == null || mysqlUrl.isBlank()) {
			registry.add("spring.datasource.url", () -> "jdbc:h2:mem:" + name + ";MODE=MySQL;DB_CLOSE_DELAY=-1" + h2Settings);
			registry.add("spring.datasource.username", () -> "sa");
			registry.add("spring.datasource.password", () -> "");
		} else {
			registry.add("spring.datasource.url", () -> mysqlUrl);
			registry.add("spring.datasource.username", () -> env("ORCA_POSTPAID_TEST_MYSQL_USER", "root"));
			registry.add("spring.datasource.password", () -> env("ORCA_POSTPAID_TEST_MYSQL_PASSWORD", ""));
		}
	}

	private static String env(String name, String fallback) {
		String value = System.getenv(name);
		return value == null ? fallback : value;
	}
}
