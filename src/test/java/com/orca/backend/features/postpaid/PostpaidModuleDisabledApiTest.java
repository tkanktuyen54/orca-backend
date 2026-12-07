package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

/** K6: with {@code orca.postpaid.local-enabled=false} every {@code P/**} route answers 404 {@code Postpaid.ModuleDisabled}. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {"orca.postpaid.local-enabled=false", "orca.postpaid.demo.reset-enabled=true"})
class PostpaidModuleDisabledApiTest {

	private static final String P = PostpaidApiContract.BASE;

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcTemplate jdbc;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_module_disabled_test");
	}

	@Test
	void everyPostpaidRouteAnswersModuleDisabled() throws Exception {
		List<RequestBuilder> requests = List.of(get(P + "/lookups"), get(P + "/suppliers?flow=purchase"),
			get(P + "/suppliers/1/overview").header(ACTOR_HEADER, "viewer"), get(P + "/suppliers/1/open-period"), get(P + "/periods/1"),
			get(P + "/notifications").header(ACTOR_HEADER, "ghost"),
			post(P + "/suppliers/1/closings").contentType(MediaType.APPLICATION_JSON)
				.content("{\"version\":1}"),
			put(P + "/periods/1/payments/1").contentType(MediaType.APPLICATION_JSON).content("{"), delete(P + "/documents/1"),
			multipart(P + "/documents").file(new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[] {1})),
			post(P + "/demo/reset"), get(P), get(P + "/not-a-route"));
		for (var request : requests) {
			mvc.perform(request).andExpect(status().isNotFound()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.isSuccess").value(false)).andExpect(jsonPath("$.statusCode").value(404))
				.andExpect(jsonPath("$.errorCode").value("Postpaid.ModuleDisabled")).andExpect(jsonPath("$.errorType").value("NotFound"))
				.andExpect(jsonPath("$.message").value("Chức năng thanh toán trả sau đang tắt."));
		}
	}

	@Test
	void resetDoesNotRunAndOtherFeaturesStayAvailable() throws Exception {
		long periods = jdbc.queryForObject("SELECT COUNT(*) FROM postpaid_period", Long.class);
		jdbc.update("UPDATE postpaid_supplier SET ledger_version = 9 WHERE id = 1");
		mvc.perform(post(P + "/demo/reset")).andExpect(status().isNotFound());
		assertThat(jdbc.queryForObject("SELECT ledger_version FROM postpaid_supplier WHERE id = 1", Integer.class)).isEqualTo(9);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM postpaid_period", Long.class)).isEqualTo(periods);
		mvc.perform(get("/api/health")).andExpect(status().isOk());
		mvc.perform(get("/api/tasks")).andExpect(status().isOk());
		mvc.perform(get(P + "-other")).andExpect(status().isNotFound()).andExpect(content().string(""));
	}
}
