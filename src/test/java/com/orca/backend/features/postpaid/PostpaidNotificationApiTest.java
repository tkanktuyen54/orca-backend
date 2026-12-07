package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.DEMO_RESET;
import static com.orca.backend.features.postpaid.PostpaidApiContract.NOTIFICATIONS;
import static com.orca.backend.features.postpaid.PostpaidApiContract.PERIOD_PAYMENT;
import static com.orca.backend.features.postpaid.PostpaidApiContract.PERIOD_PAYMENTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.orca.backend.features.postpaid.dto.MutationAction;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.repository.PostpaidNotificationRepository;
import com.orca.backend.features.postpaid.repository.PostpaidNotificationRepository.NewNotification;
import com.orca.backend.features.postpaid.service.PostpaidActivityService;
import com.orca.backend.features.postpaid.service.PostpaidActor;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidLedger.Period;
import com.orca.backend.features.postpaid.service.PostpaidLedgerService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Payment notifications and the inbox (BE-4): E7, E8 of the checklist, D15, D24, D25, K5 and GĐ 14. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidTestClock.Config.class)
@TestPropertySource(properties = "orca.postpaid.demo.reset-enabled=true")
class PostpaidNotificationApiTest {

	private static final LocalDate T = PostpaidTestClock.today(PostpaidTestClock.DEFAULT_INSTANT);
	private static final String NOW = "2026-04-15T03:00:00Z";
	private static final String SUPPLIER = "Petrolimex Cầu Giấy";
	private static final int UNPAID = -3;
	private static final int PARTIAL_DUE_SOON = -12;

	@Autowired
	private MockMvc mvc;
	@Autowired
	private PostpaidTestClock clock;
	@Autowired
	private PostpaidLedgerService ledgers;
	@Autowired
	private PostpaidActivityService activities;
	@Autowired
	private PostpaidNotificationRepository notifications;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private PlatformTransactionManager transactionManager;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_notification_test");
	}

	@BeforeEach
	void resetDemo() throws Exception {
		clock.reset();
		mvc.perform(post(DEMO_RESET)).andExpect(status().isOk());
	}

	@Test
	void seededInboxesAreReadNewestFirstAndOnlyTheActorsOwn() throws Exception {
		for (var actor : PostpaidActorResolver.all()) {
			var inbox = inbox(actor.username(), null);
			assertThat(inbox.get("unreadCount").asLong()).as(actor.username()).isZero();
			var items = items(inbox);
			assertThat(items).as(actor.username()).hasSizeLessThanOrEqualTo(100);
			assertThat(items).allMatch(item -> item.get("isRead").asBoolean());
			expectNewestFirst(items);
			Set<String> expected = actor.canPay() ? Set.of("close")
				: actor == PostpaidActorResolver.CLOSER ? Set.of("recordPayment") : Set.of();
			assertThat(items.stream().map(item -> item.get("action").asString()).distinct()).as(actor.username())
				.containsExactlyInAnyOrderElementsOf(expected);
			assertThat(items).allMatch(item -> item.get("actor").get("id").asLong() != actor.id());
		}
		assertThat(items(inbox("closer", null))).isNotEmpty();
		assertThat(items(inbox("viewer", null))).isEmpty();
		mvc.perform(get(NOTIFICATIONS)).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items.length()").value(items(inbox("admin", null)).size()));
	}

	@Test
	void recordingAndEditingAPaymentNotifiesTheCloserOfThePeriod() throws Exception {
		var period = seeded(UNPAID);
		var before = snapshot();
		var paid = data(record(period, period.version(), 5_000_000, "payer"));
		var fresh = fresh("closer", before);
		assertThat(fresh).hasSize(1);
		var notification = fresh.getFirst();
		assertThat(notification.get("action").asString()).isEqualTo("recordPayment");
		assertThat(notification.get("module").asString()).isEqualTo("Cây dầu");
		assertThat(notification.get("feature").asString()).isEqualTo("Thanh toán trả sau");
		assertThat(notification.get("content").asString()).isEqualTo("Nhà cung cấp " + SUPPLIER + " vừa được ghi nhận thanh toán kỳ "
			+ range(period) + " bởi Người ghi nhận thanh toán.");
		assertThat(notification.get("content").asString()).doesNotContain("[", "]", "N5");
		assertThat(notification.get("supplierId").asLong()).isEqualTo(1);
		assertThat(notification.get("periodId").asLong()).isEqualTo(period.id());
		assertThat(notification.get("actor")).isEqualTo(json.readTree(json.writeValueAsString(PostpaidActorResolver.PAYER.ref())));
		assertThat(notification.get("isRead").asBoolean()).isFalse();
		assertThat(notification.get("createdAt").asString()).isEqualTo(NOW);
		assertThat(inbox("closer", null).get("unreadCount").asLong()).isEqualTo(1);
		expectNoneFor(before, "admin", "payer", "viewer");

		before = snapshot();
		clock.advance(Duration.ofMinutes(1));
		long paymentId = paid.at("/period/payments/0/id").asLong();
		mvc.perform(put(PERIOD_PAYMENT, period.id(), paymentId).header(ACTOR_HEADER, "payer").contentType(MediaType.APPLICATION_JSON)
			.content(body(paid.at("/period/version").asInt(), 2_500_000))).andExpect(status().isOk());
		fresh = fresh("closer", before);
		assertThat(fresh).hasSize(1);
		assertThat(fresh.getFirst().get("action").asString()).isEqualTo("updatePayment");
		assertThat(fresh.getFirst().get("content").asString()).isEqualTo("Nhà cung cấp " + SUPPLIER
			+ " vừa được cập nhật ghi nhận thanh toán kỳ " + range(period) + " bởi Người ghi nhận thanh toán.");
		assertThat(fresh.getFirst().get("createdAt").asString()).isEqualTo("2026-04-15T03:01:00Z");
		expectNoneFor(before, "admin", "payer", "viewer");

		before = snapshot();
		var admin = data(record(period, version(period.id()), 1_000, "admin"));
		fresh = fresh("closer", before);
		assertThat(fresh).hasSize(1);
		assertThat(fresh.getFirst().get("content").asString()).endsWith(" bởi Quản trị viên.");
		assertThat(fresh.getFirst().get("actor").get("username").asString()).isEqualTo("admin");
		assertThat(admin.at("/period/paymentCount").asInt()).isEqualTo(2);
		expectNoneFor(before, "admin", "payer", "viewer");

		var closer = items(inbox("closer", null));
		expectNewestFirst(closer);
		assertThat(closer.subList(0, 3).stream().map(item -> item.get("action").asString()))
			.containsExactly("recordPayment", "updatePayment", "recordPayment");
		assertThat(inbox("closer", null).get("unreadCount").asLong()).isEqualTo(3);
	}

	@Test
	void noPaymentNotificationWhenTheCloserRecordsThePayment() throws Exception {
		var period = seeded(UNPAID);
		jdbc.update("UPDATE postpaid_period SET closed_by = ? WHERE id = ?", PostpaidActorResolver.ADMIN.id(), period.id());
		var before = snapshot();
		var paid = data(record(period, period.version(), 1_000, "admin"));
		mvc.perform(put(PERIOD_PAYMENT, period.id(), paid.at("/period/payments/0/id").asLong()).header(ACTOR_HEADER, "admin")
			.contentType(MediaType.APPLICATION_JSON).content(body(paid.at("/period/version").asInt(), 2_000))).andExpect(status().isOk());
		expectNoneFor(before, "admin", "closer", "payer", "viewer");
		assertThat(activities.history(period.id()).stream().map(activity -> activity.action())).startsWith(MutationAction.UPDATE_PAYMENT,
			MutationAction.RECORD_PAYMENT);

		before = snapshot();
		record(period, version(period.id()), 1_000, "payer");
		assertThat(fresh("admin", before)).hasSize(1);
		expectNoneFor(before, "closer", "payer", "viewer");
	}

	@Test
	void unreadOnlyReturnsUnreadItemsAndTheCountCoversTheWholeInbox() throws Exception {
		var unpaid = seeded(UNPAID);
		var partial = seeded(PARTIAL_DUE_SOON);
		record(unpaid, unpaid.version(), 1_000, "payer");
		record(partial, partial.version(), 1_000, "payer");
		var unread = inbox("closer", true);
		var items = items(unread);
		assertThat(unread.get("unreadCount").asLong()).isEqualTo(2);
		assertThat(items).hasSize(2).allMatch(item -> !item.get("isRead").asBoolean());
		assertThat(items.stream().map(item -> item.get("periodId").asLong())).containsExactly(partial.id(), unpaid.id());
		assertThat(items.get(0).get("id").asLong()).isGreaterThan(items.get(1).get("id").asLong());
		assertThat(items.get(0).get("createdAt").asString()).isEqualTo(items.get(1).get("createdAt").asString());
		var all = inbox("closer", false);
		assertThat(all.get("unreadCount").asLong()).isEqualTo(2);
		assertThat(items(all).subList(0, 2)).isEqualTo(items);
		assertThat(items(all).size()).isGreaterThan(2);
		assertThat(items(inbox("payer", true))).isEmpty();
		assertThat(inbox("payer", true).get("unreadCount").asLong()).isZero();
	}

	@Test
	void inboxIsCappedAtOneHundredNewestByTimeThenId() throws Exception {
		Instant base = PostpaidTestClock.DEFAULT_INSTANT.minus(Duration.ofDays(1));
		var period = seeded(UNPAID);
		Map<Long, Instant> created = new HashMap<>();
		new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
			for (int index = 0; index < 120; index++) {
				Instant at = base.plusSeconds(index / 3 * 60L);
				created.put(notifications.insert(new NewNotification(PostpaidActorResolver.VIEWER.id(), MutationAction.RECORD_PAYMENT,
					"Thông báo " + index, 1, period.id(), PostpaidActorResolver.PAYER.id(), at)), at);
			}
		});
		jdbc.update("UPDATE postpaid_notification SET is_read = TRUE WHERE recipient_id = ? AND content LIKE 'Thông báo 1_'",
			PostpaidActorResolver.VIEWER.id());
		long read = jdbc.queryForObject("SELECT COUNT(*) FROM postpaid_notification WHERE recipient_id = ? AND is_read = TRUE",
			Long.class, PostpaidActorResolver.VIEWER.id());
		var inbox = inbox("viewer", null);
		var items = items(inbox);
		assertThat(items).hasSize(100);
		expectNewestFirst(items);
		var expectedIds = created.entrySet().stream()
			.sorted(
				Map.Entry.<Long, Instant>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
			.limit(100).map(Map.Entry::getKey).toList();
		assertThat(items.stream().map(item -> item.get("id").asLong())).containsExactlyElementsOf(expectedIds);
		assertThat(inbox.get("unreadCount").asLong()).isEqualTo(120 - read);
		var unread = items(inbox("viewer", true));
		assertThat(unread).hasSize(100).allMatch(item -> !item.get("isRead").asBoolean());
		expectNewestFirst(unread);
	}

	@Test
	void inboxRejectsUnknownActorsAndBadFlags() throws Exception {
		mvc.perform(get(NOTIFICATIONS).header(ACTOR_HEADER, "ghost")).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing"));
		mvc.perform(get(NOTIFICATIONS).param("unreadOnly", "maybe")).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("Validation.Failed"))
			.andExpect(jsonPath("$.fieldErrors.unreadOnly[0].code").value("Validation.Failed"));
	}

	private Period seeded(int offset) {
		LocalDate endDate = T.plusDays(offset);
		return ledgers.load(1, PostpaidFlow.PURCHASE).closedPeriods().stream().filter(period -> period.endDate().equals(endDate))
			.findFirst().orElseThrow();
	}

	private int version(long periodId) {
		return ledgers.loadForPeriod(periodId).find(periodId).orElseThrow().version();
	}

	private static String range(Period period) {
		return PostpaidTestClock.dayMonth(period.startDate()) + "-" + PostpaidTestClock.dayMonth(period.endDate());
	}

	private ResultActions record(Period period, int version, long amount, String actor) throws Exception {
		return mvc.perform(post(PERIOD_PAYMENTS, period.id()).header(ACTOR_HEADER, actor).contentType(MediaType.APPLICATION_JSON)
			.content(body(version, amount))).andExpect(status().isOk());
	}

	private static String body(int version, long amount) {
		return "{\"version\":%d,\"type\":\"partial\",\"amount\":%d,\"paidAt\":\"%s\"}".formatted(version, amount, NOW);
	}

	private JsonNode data(ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
	}

	private JsonNode inbox(String actor, Boolean unreadOnly) throws Exception {
		var request = get(NOTIFICATIONS).header(ACTOR_HEADER, actor);
		return data(mvc.perform(unreadOnly == null ? request : request.param("unreadOnly", unreadOnly.toString()))
			.andExpect(status().isOk()).andExpect(jsonPath("$.isSuccess").value(true)));
	}

	private static List<JsonNode> items(JsonNode inbox) {
		return inbox.get("items").valueStream().toList();
	}

	/** Notification IDs of every actor, to find what one mutation added. */
	private Map<String, List<Long>> snapshot() throws Exception {
		Map<String, List<Long>> ids = new HashMap<>();
		for (PostpaidActor actor : PostpaidActorResolver.all()) {
			ids.put(actor.username(), items(inbox(actor.username(), null)).stream().map(item -> item.get("id").asLong()).toList());
		}
		return ids;
	}

	private List<JsonNode> fresh(String actor, Map<String, List<Long>> before) throws Exception {
		return items(inbox(actor, null)).stream().filter(item -> !before.get(actor).contains(item.get("id").asLong())).toList();
	}

	private void expectNoneFor(Map<String, List<Long>> before, String... actors) throws Exception {
		for (String actor : actors) {
			assertThat(fresh(actor, before)).as(actor).isEmpty();
		}
	}

	/** {@code createdAt} descending, then {@code id} descending (K5). */
	private static void expectNewestFirst(List<JsonNode> items) {
		List<JsonNode> sorted = new ArrayList<>(items);
		sorted.sort(Comparator.<JsonNode, Instant>comparing(item -> Instant.parse(item.get("createdAt").asString())).reversed()
			.thenComparing(Comparator.<JsonNode>comparingLong(item -> item.get("id").asLong()).reversed()));
		assertThat(items).isEqualTo(sorted);
	}
}
