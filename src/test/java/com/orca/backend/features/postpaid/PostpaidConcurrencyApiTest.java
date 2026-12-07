package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.DEMO_RESET;
import static com.orca.backend.features.postpaid.PostpaidApiContract.PERIOD_PAYMENTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository;
import com.orca.backend.features.postpaid.service.PostpaidActivityService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * C6, C8 and D9 with two mutations of one supplier at the same time (Feature 12.05 #53). The first request is held after its
 * writes, before history, notifications and commit, while the second one is shown to be waiting for the supplier lock; then the
 * first one commits. Closings and payments lock the supplier, then the period, and read their guards after both locks, so the
 * second request gets the K8 conflict of the committed state instead of a deadlock. Seed at {@code T = 2026-04-15}: NCC 1's
 * latest period ends T−3 ({@code version = 1}, three orders, two statements, no payment), its open period runs T−2…T. Run it on
 * MySQL with {@code ORCA_POSTPAID_TEST_MYSQL_URL}: H2 takes no lock on the supplier row for the notification's foreign key.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidTestClock.Config.class)
@TestPropertySource(properties = "orca.postpaid.demo.reset-enabled=true")
class PostpaidConcurrencyApiTest {

	private static final LocalDate T = PostpaidTestClock.today(PostpaidTestClock.DEFAULT_INSTANT);
	private static final String NOW = "2026-04-15T03:00:00Z";
	private static final String SECOND = "postpaid-second-request";
	private static final long WAIT_SECONDS = 20;

	@Autowired
	private MockMvc mvc;
	@Autowired
	private PostpaidTestClock clock;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@MockitoSpyBean
	private PostpaidActivityService activities;
	@MockitoSpyBean
	private PostpaidSupplierRepository suppliers;

	private final ExecutorService first = Executors.newSingleThreadExecutor(task -> new Thread(task, "postpaid-first-request"));
	private final ExecutorService second = Executors.newSingleThreadExecutor(task -> new Thread(task, SECOND));
	private final CountDownLatch firstHeld = new CountDownLatch(1);
	private final CountDownLatch releaseFirst = new CountDownLatch(1);
	private final CountDownLatch secondLocking = new CountDownLatch(1);
	private final AtomicBoolean holding = new AtomicBoolean(true);

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_concurrency_test", ";LOCK_TIMEOUT=" + WAIT_SECONDS * 1000);
	}

	@BeforeEach
	void resetDemo() throws Exception {
		clock.reset();
		mvc.perform(post(DEMO_RESET)).andExpect(status().isOk());
		// Both spied beans require a transaction even while they are being stubbed.
		new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
			doAnswer(this::holdFirst).when(activities).recordPayment(any(), any(), anyInt(), anyLong(), any(), any());
			doAnswer(this::holdFirst).when(activities).recordClosing(any(), any(), any(), any());
			doAnswer(invocation -> {
				if (Thread.currentThread().getName().equals(SECOND)) {
					secondLocking.countDown();
				}
				return invocation.callRealMethod();
			}).when(suppliers).lockById(anyLong(), any());
		});
	}

	@AfterEach
	void stopRequests() {
		releaseFirst.countDown();
		first.shutdownNow();
		second.shutdownNow();
	}

	@Test
	void paymentCommittedFirstMakesTheReClosingNotEditable() throws Exception {
		long periodId = latestPeriodId();
		var before = state(periodId);
		var outcome = race(payment(periodId, 1, 1_000), reClosing(periodId, 1, T, documentIds(periodId)));

		assertThat(outcome.first().status()).isEqualTo(200);
		expectError(outcome.second(), 409, "Postpaid.PeriodNotEditable");
		var after = state(periodId);
		assertThat(after.get("period")).containsEntry("version", 2).containsEntry("end_date", T.minusDays(3).toString())
			.containsEntry("total_amount", 25_000_000L);
		assertThat(after.get("payments")).isEqualTo(List.of(Map.of("payment_no", 1, "amount", 1_000L)));
		assertThat(after.get("orders")).isEqualTo(before.get("orders"));
		assertThat(after.get("documents")).isEqualTo(before.get("documents"));
		assertThat(after.get("ledgerVersion")).isEqualTo(before.get("ledgerVersion"));
		assertThat(after.get("activities")).isEqualTo(List.of("close", "recordPayment"));
		assertThat(newNotifications(before, after)).containsExactly("recordPayment");
	}

	@Test
	void reClosingCommittedFirstMakesThePaymentAVersionConflict() throws Exception {
		long periodId = latestPeriodId();
		var before = state(periodId);
		var outcome = race(reClosing(periodId, 1, T, documentIds(periodId)), payment(periodId, 1, 1_000));

		assertThat(outcome.first().status()).isEqualTo(200);
		expectError(outcome.second(), 409, "Postpaid.VersionConflict");
		var after = state(periodId);
		assertThat(after.get("period")).containsEntry("version", 2).containsEntry("end_date", T.toString())
			.containsEntry("total_amount", 40_000_000L);
		assertThat(after.get("payments")).isEqualTo(List.of());
		assertThat((List<?>) after.get("orders")).hasSize(6);
		assertThat(after.get("documents")).isEqualTo(before.get("documents"));
		assertThat(after.get("ledgerVersion")).isEqualTo((int) before.get("ledgerVersion") + 1);
		assertThat(after.get("activities")).isEqualTo(List.of("close", "updateClosing"));
		assertThat(newNotifications(before, after)).isNotEmpty().allMatch("updateClosing"::equals);
	}

	@Test
	void twoPaymentsWithTheSameVersionRecordOnlyOne() throws Exception {
		long periodId = latestPeriodId();
		var before = state(periodId);
		var outcome = race(payment(periodId, 1, 1_000), payment(periodId, 1, 2_000));

		assertThat(outcome.first().status()).isEqualTo(200);
		expectError(outcome.second(), 409, "Postpaid.VersionConflict");
		var after = state(periodId);
		assertThat(after.get("period")).containsEntry("version", 2);
		assertThat(after.get("payments")).isEqualTo(List.of(Map.of("payment_no", 1, "amount", 1_000L)));
		assertThat(after.get("activities")).isEqualTo(List.of("close", "recordPayment"));
		assertThat(newNotifications(before, after)).containsExactly("recordPayment");
	}

	@Test
	void twoReClosingsWithTheSameVersionKeepOnlyTheFirst() throws Exception {
		long periodId = latestPeriodId();
		var documents = documentIds(periodId);
		var before = state(periodId);
		var outcome = race(reClosing(periodId, 1, T, documents), reClosing(periodId, 1, T.minusDays(1), documents));

		assertThat(outcome.first().status()).isEqualTo(200);
		expectError(outcome.second(), 409, "Postpaid.VersionConflict");
		var after = state(periodId);
		assertThat(after.get("period")).containsEntry("version", 2).containsEntry("end_date", T.toString());
		assertThat((List<?>) after.get("orders")).hasSize(6);
		assertThat(after.get("ledgerVersion")).isEqualTo((int) before.get("ledgerVersion") + 1);
		assertThat(after.get("activities")).isEqualTo(List.of("close", "updateClosing"));
	}

	@Test
	void twoClosingsOfTheOpenPeriodWithTheSameVersionCreateOnlyOnePeriod() throws Exception {
		long latest = latestPeriodId();
		var before = state(latest);
		var outcome = race(closing(1, T.minusDays(1)), closing(1, T));

		assertThat(outcome.first().status()).isEqualTo(200);
		expectError(outcome.second(), 409, "Postpaid.VersionConflict");
		var periods = jdbc.queryForList("SELECT end_date FROM postpaid_period WHERE supplier_id = 1 AND start_date > ?", String.class,
			T.minusDays(3));
		assertThat(periods).containsExactly(T.minusDays(1).toString());
		assertThat(state(latest).get("ledgerVersion")).isEqualTo((int) before.get("ledgerVersion") + 1);
	}

	/**
	 * Sends {@code winner}, holds it after its writes, sends {@code loser} and checks that it waits for the supplier lock, then lets
	 * {@code winner} commit and returns both responses.
	 */
	private Outcome race(MockHttpServletRequestBuilder winner, MockHttpServletRequestBuilder loser) throws Exception {
		var firstResponse = CompletableFuture.supplyAsync(() -> perform(winner), first);
		assertThat(firstHeld.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("first request reached its history step").isTrue();
		var secondResponse = CompletableFuture.supplyAsync(() -> perform(loser), second);
		assertThat(secondLocking.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("second request asked for the supplier lock").isTrue();
		Thread.sleep(300);
		assertThat(secondResponse).as("second request waits for the first one").isNotDone();
		releaseFirst.countDown();
		return new Outcome(firstResponse.get(WAIT_SECONDS, TimeUnit.SECONDS), secondResponse.get(WAIT_SECONDS, TimeUnit.SECONDS));
	}

	private Object holdFirst(InvocationOnMock invocation) throws Throwable {
		if (holding.compareAndSet(true, false)) {
			firstHeld.countDown();
			if (!releaseFirst.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("first request was never released");
			}
		}
		return invocation.callRealMethod();
	}

	private Response perform(MockHttpServletRequestBuilder request) {
		try {
			var response = mvc.perform(request).andReturn().getResponse();
			return new Response(response.getStatus(), json.readTree(response.getContentAsString(StandardCharsets.UTF_8)));
		} catch (Exception error) {
			throw new IllegalStateException(error);
		}
	}

	private static void expectError(Response response, int status, String code) {
		assertThat(response.status()).as(response.body().toString()).isEqualTo(status);
		assertThat(response.body().get("isSuccess").asBoolean()).isFalse();
		assertThat(response.body().get("errorCode").asString()).isEqualTo(code);
	}

	private MockHttpServletRequestBuilder payment(long periodId, int version, long amount) {
		return send(post(PERIOD_PAYMENTS, periodId), "payer",
			Map.of("version", version, "type", "partial", "amount", amount, "paidAt", NOW));
	}

	private MockHttpServletRequestBuilder reClosing(long periodId, int version, LocalDate endDate, List<Long> documentIds) {
		return send(put(PostpaidApiContract.BASE + "/periods/" + periodId + "/closing"), "closer",
			Map.of("version", version, "endDate", endDate.toString(), "documentIds", documentIds));
	}

	private MockHttpServletRequestBuilder closing(int version, LocalDate endDate) {
		return send(post(PostpaidApiContract.BASE + "/suppliers/1/closings").param("flow", "purchase"), "closer",
			Map.of("version", version, "endDate", endDate.toString()));
	}

	private MockHttpServletRequestBuilder send(MockHttpServletRequestBuilder request, String actor, Map<String, Object> body) {
		return request.header(ACTOR_HEADER, actor).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
	}

	private long latestPeriodId() {
		return jdbc.queryForObject("SELECT id FROM postpaid_period WHERE supplier_id = 1 ORDER BY start_date DESC LIMIT 1", Long.class);
	}

	private List<Long> documentIds(long periodId) {
		return jdbc.queryForList("SELECT id FROM postpaid_document WHERE period_id = ? ORDER BY uploaded_at, id", Long.class, periodId);
	}

	/** Rows either mutation may touch, read back after both requests ended. */
	private Map<String, Object> state(long periodId) {
		Map<String, Object> state = new HashMap<>();
		var period = jdbc.queryForMap("SELECT version, end_date, total_amount FROM postpaid_period WHERE id = ?", periodId);
		state.put("period", Map.of("version", ((Number) period.get("version")).intValue(), "end_date", period.get("end_date").toString(),
			"total_amount", ((Number) period.get("total_amount")).longValue()));
		state.put("payments", jdbc.query("SELECT payment_no, amount FROM postpaid_payment WHERE period_id = ? ORDER BY payment_no",
			(row, _) -> Map.of("payment_no", row.getInt(1), "amount", row.getLong(2)), periodId));
		state.put("orders", jdbc.queryForList("SELECT id FROM postpaid_purchase_order WHERE period_id = ? ORDER BY id", Long.class,
			periodId));
		state.put("documents", documentIds(periodId));
		state.put("ledgerVersion", jdbc.queryForObject("SELECT ledger_version FROM postpaid_supplier WHERE id = 1", Integer.class));
		state.put("activities", jdbc.queryForList("SELECT action_name FROM postpaid_activity WHERE period_id = ? ORDER BY id",
			String.class, periodId));
		state.put("notifications", jdbc.queryForList("SELECT id FROM postpaid_notification ORDER BY id", Long.class));
		return state;
	}

	private List<String> newNotifications(Map<String, Object> before, Map<String, Object> after) {
		long last = ((List<?>) before.get("notifications")).stream().mapToLong(id -> (Long) id).max().orElse(0);
		assertThat(((List<?>) after.get("notifications")).size()).isGreaterThan(((List<?>) before.get("notifications")).size());
		return jdbc.queryForList("SELECT action_name FROM postpaid_notification WHERE id > ? ORDER BY id", String.class, last);
	}

	private record Response(int status, JsonNode body) {
	}

	private record Outcome(Response first, Response second) {
	}
}
