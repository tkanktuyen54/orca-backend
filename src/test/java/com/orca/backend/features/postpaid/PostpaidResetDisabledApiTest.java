package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.DEMO_RESET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.orca.backend.features.postpaid.repository.PostpaidDemoRepository;

/** K6, E10: {@code orca.postpaid.demo.reset-enabled} is off by default, so reset is 404 and the seed stays as it is. */
@SpringBootTest
@AutoConfigureMockMvc
class PostpaidResetDisabledApiTest {

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcTemplate jdbc;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_reset_disabled_test");
	}

	@Test
	void resetIsModuleDisabledForEveryActorAndChangesNothing() throws Exception {
		jdbc.update("UPDATE postpaid_supplier SET ledger_version = 4 WHERE id = 2");
		var before = counts();
		for (String actor : List.of("admin", "closer", "viewer", "ghost")) {
			mvc.perform(post(DEMO_RESET).header(ACTOR_HEADER, actor)).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.isSuccess").value(false)).andExpect(jsonPath("$.errorCode").value("Postpaid.ModuleDisabled"))
				.andExpect(jsonPath("$.errorType").value("NotFound"));
		}
		mvc.perform(post(DEMO_RESET)).andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("Postpaid.ModuleDisabled"));
		assertThat(counts()).isEqualTo(before);
		assertThat(jdbc.queryForObject("SELECT ledger_version FROM postpaid_supplier WHERE id = 2", Integer.class)).isEqualTo(4);
	}

	@Test
	void startupSeedRanOnceOnTheEmptyDatabase() {
		assertThat(counts()).containsEntry("postpaid_supplier", 6L).containsEntry("postpaid_employee", 3L)
			.containsEntry("postpaid_period", 11L).containsEntry("postpaid_document", 2L);
	}

	private Map<String, Long> counts() {
		return PostpaidDemoRepository.TABLES.stream().collect(java.util.stream.Collectors.toMap(table -> table,
			table -> jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class)));
	}
}
