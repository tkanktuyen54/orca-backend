package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.DEMO_RESET;
import static com.orca.backend.features.postpaid.dto.PeriodAction.CLOSE;
import static com.orca.backend.features.postpaid.dto.PeriodAction.RECORD_PAYMENT;
import static com.orca.backend.features.postpaid.dto.PeriodAction.UPDATE_CLOSING;
import static com.orca.backend.features.postpaid.dto.PeriodAction.UPDATE_PAYMENT;
import static com.orca.backend.features.postpaid.dto.PeriodAction.VIEW_ACTIVITY;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.ADMIN;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.CLOSER;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.PAYER;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.VIEWER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.orca.backend.features.postpaid.dto.DueState;
import com.orca.backend.features.postpaid.dto.MonthStatus;
import com.orca.backend.features.postpaid.dto.MutationAction;
import com.orca.backend.features.postpaid.dto.PaymentTermBasis;
import com.orca.backend.features.postpaid.dto.PeriodAction;
import com.orca.backend.features.postpaid.dto.PeriodStatus;
import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.dto.PostpaidMonthSummaryDto;
import com.orca.backend.features.postpaid.repository.PostpaidPeriodRepository;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository;
import com.orca.backend.features.postpaid.service.PostpaidActivityService;
import com.orca.backend.features.postpaid.service.PostpaidActor;
import com.orca.backend.features.postpaid.service.PostpaidLedger;
import com.orca.backend.features.postpaid.service.PostpaidLedger.Period;
import com.orca.backend.features.postpaid.service.PostpaidLedgerService;
import com.orca.backend.features.postpaid.service.PostpaidNotificationService;

import tools.jackson.databind.json.JsonMapper;

/** Seed, reset, ledger and clock of BE-0: B5, B6, B7, B11, B12, C3, A8, E10, D22, D24, K5, K6. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidTestClock.Config.class)
@TestPropertySource(properties = "orca.postpaid.demo.reset-enabled=true")
class PostpaidDemoApiTest {

	private static final LocalDate T = PostpaidTestClock.today(PostpaidTestClock.DEFAULT_INSTANT);

	@Autowired
	private MockMvc mvc;
	@Autowired
	private PostpaidTestClock clock;
	@Autowired
	private PostpaidLedgerService ledgers;
	@Autowired
	private PostpaidActivityService activities;
	@Autowired
	private PostpaidNotificationService notifications;
	@Autowired
	private PostpaidPeriodRepository periods;
	@Autowired
	private PostpaidSupplierRepository suppliers;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private PlatformTransactionManager transactionManager;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_demo_test");
	}

	@BeforeEach
	void resetDemo() throws Exception {
		clock.reset();
		mvc.perform(post(DEMO_RESET)).andExpect(status().isOk());
	}

	@Test
	void resetReturnsTheSeedInstantAndBusinessDate() throws Exception {
		mvc.perform(post(DEMO_RESET).header(ACTOR_HEADER, "admin")).andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true)).andExpect(jsonPath("$.data.seededAt").value("2026-04-15T03:00:00Z"))
			.andExpect(jsonPath("$.data.today").value("2026-04-15"));
	}

	@Test
	void resetNeedsAdminAndForbiddenCallsChangeNothing() throws Exception {
		jdbc.update("UPDATE postpaid_supplier SET ledger_version = 7 WHERE id = 1");
		var before = snapshot();
		for (String actor : List.of("closer", "payer", "viewer", "ghost")) {
			mvc.perform(post(DEMO_RESET).header(ACTOR_HEADER, actor)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.isSuccess").value(false)).andExpect(jsonPath("$.statusCode").value(403))
				.andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing")).andExpect(jsonPath("$.errorType").value("Forbidden"));
		}
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void resetRestoresTheSameSeedAndKeepsOtherFeatureData() throws Exception {
		var seeded = snapshot();
		jdbc.update("INSERT INTO tasks (title, completed) VALUES ('Giữ nguyên khi reset', FALSE)");
		long tasks = count("tasks");
		long fuelSequences = count("fuel_station_code_sequence");
		jdbc.update("UPDATE postpaid_supplier SET ledger_version = 5 WHERE id = 2");
		jdbc.update("DELETE FROM postpaid_notification WHERE recipient_id = 3");
		assertThat(snapshot()).isNotEqualTo(seeded);

		mvc.perform(post(DEMO_RESET).header(ACTOR_HEADER, "admin")).andExpect(status().isOk());

		assertThat(snapshot()).isEqualTo(seeded);
		assertThat(count("tasks")).isEqualTo(tasks);
		assertThat(count("fuel_station_code_sequence")).isEqualTo(fuelSequences);
		jdbc.update("DELETE FROM tasks WHERE title = 'Giữ nguyên khi reset'");
	}

	@Test
	void seedOnlyListsPostpaidPurchaseSuppliers() {
		assertThat(suppliers.findAll(PostpaidFlow.PURCHASE)).extracting(PostpaidSupplierRepository.SupplierRecord::code)
			.containsExactly("NCC-TS-01", "NCC-TS-02", "NCC-TS-03", "NCC-TS-04");
		assertThat(suppliers.findById(5, PostpaidFlow.PURCHASE)).isEmpty();
		assertThat(suppliers.findById(6, PostpaidFlow.PURCHASE)).isEmpty();
		assertThat(count("postpaid_supplier")).isEqualTo(6);
	}

	@Test
	void supplierOneCoversTheWholeLifecycle() {
		var ledger = ledgers.load(1, PostpaidFlow.PURCHASE);
		assertThat(ledger.closedPeriods()).extracting(Period::endDate).containsExactly(T.minusDays(400), T.minusDays(70),
			T.minusDays(45), T.minusDays(30), T.minusDays(12), T.minusDays(3));
		assertThat(ledger.closedPeriods()).extracting(Period::status).containsExactly(PeriodStatus.SETTLED, PeriodStatus.SETTLED,
			PeriodStatus.OVERDUE, PeriodStatus.OVERDUE, PeriodStatus.PARTIALLY_PAID, PeriodStatus.UNPAID);
		assertThat(ledger.closedPeriods()).extracting(Period::dueState).containsExactly(DueState.NORMAL, DueState.NORMAL,
			DueState.OVERDUE, DueState.OVERDUE, DueState.DUE_SOON, DueState.NORMAL);
		assertThat(ledger.closedPeriods()).extracting(Period::totalAmount).containsExactly(40_000_000L, 30_000_000L, 25_000_000L,
			50_000_000L, 50_000_000L, 25_000_000L);
		assertThat(ledger.closedPeriods()).extracting(Period::paidAmount).containsExactly(40_000_000L, 30_000_000L, 0L, 20_000_000L,
			25_000_000L, 0L);
		assertThat(ledger.closedPeriods().get(4).daysUntilDue()).isEqualTo(3);
		assertThat(ledger.closedPeriods().get(5).daysUntilDue()).isEqualTo(12);
		assertThat(ledger.closedPeriods().get(5).documentCount()).isEqualTo(2);
		for (int index = 1; index < ledger.closedPeriods().size(); index++) {
			assertThat(ledger.closedPeriods().get(index).startDate())
				.isEqualTo(ledger.closedPeriods().get(index - 1).endDate().plusDays(1));
		}

		var open = ledger.open().orElseThrow();
		assertThat(open.status()).isEqualTo(PeriodStatus.OPEN);
		assertThat(open.startDate()).isEqualTo(T.minusDays(2));
		assertThat(open.endDate()).isEqualTo(T);
		assertThat(open.purchaseOrderCount()).isEqualTo(3);
		assertThat(open.totalAmount()).isEqualTo(15_000_000);
		assertThat(open.dueState()).isEqualTo(DueState.NONE);
		assertThat(open.version()).isEqualTo(ledger.ledgerVersion());
		assertThat(ledger.openPurchaseOrders()).extracting(order -> PostpaidTestClock.today(order.orderedAt()))
			.containsExactly(T.minusDays(2), T.minusDays(1), T);

		assertThat(actions(ledger, ADMIN)).containsExactly(List.of(UPDATE_PAYMENT, VIEW_ACTIVITY), List.of(UPDATE_PAYMENT, VIEW_ACTIVITY),
			List.of(RECORD_PAYMENT, VIEW_ACTIVITY), List.of(RECORD_PAYMENT, UPDATE_PAYMENT, VIEW_ACTIVITY),
			List.of(RECORD_PAYMENT, UPDATE_PAYMENT, VIEW_ACTIVITY), List.of(UPDATE_CLOSING, RECORD_PAYMENT, VIEW_ACTIVITY), List.of(CLOSE));
		assertThat(actions(ledger, CLOSER)).containsExactly(List.of(VIEW_ACTIVITY), List.of(VIEW_ACTIVITY), List.of(VIEW_ACTIVITY),
			List.of(VIEW_ACTIVITY), List.of(VIEW_ACTIVITY), List.of(UPDATE_CLOSING, VIEW_ACTIVITY), List.of(CLOSE));
		assertThat(actions(ledger, PAYER)).containsExactly(List.of(UPDATE_PAYMENT, VIEW_ACTIVITY), List.of(UPDATE_PAYMENT, VIEW_ACTIVITY),
			List.of(RECORD_PAYMENT, VIEW_ACTIVITY), List.of(RECORD_PAYMENT, UPDATE_PAYMENT, VIEW_ACTIVITY),
			List.of(RECORD_PAYMENT, UPDATE_PAYMENT, VIEW_ACTIVITY), List.of(RECORD_PAYMENT, VIEW_ACTIVITY), List.of());
		assertThat(actions(ledger, VIEWER)).containsExactly(List.of(VIEW_ACTIVITY), List.of(VIEW_ACTIVITY), List.of(VIEW_ACTIVITY),
			List.of(VIEW_ACTIVITY), List.of(VIEW_ACTIVITY), List.of(VIEW_ACTIVITY), List.of());
	}

	@Test
	void periodDetailCarriesProgressPaymentsAndDocuments() {
		var ledger = ledgers.load(1, PostpaidFlow.PURCHASE);
		var overduePaid = ledgers.detail(ledger, ledger.closedPeriods().get(3), ADMIN);
		assertThat(overduePaid.progress().isOverdue()).isTrue();
		assertThat(overduePaid.progress().paidPercent()).isEqualTo(40);
		assertThat(overduePaid.progress().remainingAmount()).isEqualTo(30_000_000);
		assertThat(ledgers.detail(ledger, ledger.closedPeriods().get(2), ADMIN).progress()).isNull();

		var partial = ledgers.detail(ledger, ledger.closedPeriods().get(4), PAYER);
		assertThat(partial.progress().isOverdue()).isFalse();
		assertThat(partial.progress().paidPercent()).isEqualTo(50);
		assertThat(partial.payments()).extracting(payment -> payment.no()).containsExactly(2, 1);
		assertThat(partial.payments()).extracting(payment -> payment.availableActions()).containsExactly(List.of(UPDATE_PAYMENT),
			List.of());
		assertThat(partial.payments().getFirst().recordedBy()).isEqualTo(PAYER.ref());
		assertThat(partial.payments().getFirst().updatedBy()).isNull();
		assertThat(partial.summary().closedBy()).isEqualTo(CLOSER.ref());
		assertThat(partial.updatedBy()).isNull();
		assertThat(partial.purchaseOrders()).extracting(order -> order.orderedAt()).isSorted();
		assertThat(ledgers.detail(ledger, ledger.closedPeriods().get(4), CLOSER).payments())
			.allSatisfy(payment -> assertThat(payment.availableActions()).isEmpty());

		var latest = ledgers.detail(ledger, ledger.closedPeriods().get(5), VIEWER);
		assertThat(latest.documents()).hasSize(2).allSatisfy(document -> {
			assertThat(document.contentType()).isEqualTo("application/pdf");
			assertThat(document.uploadedBy()).isEqualTo(CLOSER.ref());
			assertThat(document.downloadUrl())
				.isEqualTo("/api/fuel-management/v1/postpaid-payments/documents/" + document.id() + "/content");
			assertThat(document.uploadedAt()).isBeforeOrEqualTo(latest.summary().closedAt());
		});
		assertThat(latest.purchaseOrders()).extracting(order -> PostpaidTestClock.today(order.orderedAt())).contains(T.minusDays(5),
			T.minusDays(3));
	}

	@Test
	void latestOverduePeriodWithoutPaymentsKeepsUpdateClosing() {
		var ledger = ledgers.load(2, PostpaidFlow.PURCHASE);
		assertThat(ledger.closedPeriods()).extracting(Period::status).containsExactly(PeriodStatus.SETTLED, PeriodStatus.OVERDUE,
			PeriodStatus.OVERDUE);
		var latest = ledger.closedPeriods().getLast();
		assertThat(latest.paymentCount()).isZero();
		assertThat(latest.totalAmount()).isEqualTo(55_000_000);
		assertThat(ledgers.summary(ledger, latest, ADMIN).availableActions()).containsExactly(UPDATE_CLOSING, RECORD_PAYMENT,
			VIEW_ACTIVITY);
		assertThat(ledgers.summary(ledger, latest, CLOSER).availableActions()).containsExactly(UPDATE_CLOSING, VIEW_ACTIVITY);
		assertThat(ledgers.summary(ledger, latest, PAYER).availableActions()).containsExactly(RECORD_PAYMENT, VIEW_ACTIVITY);
		assertThat(ledgers.summary(ledger, latest, VIEWER).availableActions()).containsExactly(VIEW_ACTIVITY);
		assertThat(ledgers.summary(ledger, ledger.closedPeriods().get(1), ADMIN).availableActions())
			.containsExactly(RECORD_PAYMENT, UPDATE_PAYMENT, VIEW_ACTIVITY);
		long used = ledger.closedPeriods().stream().filter(period -> period.status() != PeriodStatus.SETTLED)
			.mapToLong(Period::remainingAmount).sum();
		assertThat(used).isEqualTo(105_000_000);
		assertThat(ledger.open().orElseThrow().purchaseOrderCount()).isEqualTo(4);
	}

	@Test
	void dueDatesFollowEachSuppliersPaymentTerms() {
		var one = ledgers.load(1, PostpaidFlow.PURCHASE).closedPeriods();
		assertThat(one).allSatisfy(period -> {
			assertThat(period.paymentTermBasis()).isEqualTo(PaymentTermBasis.CLOSING_DATE);
			assertThat(period.dueDate()).isEqualTo(period.endDate().plusDays(15));
		});
		var two = ledgers.load(2, PostpaidFlow.PURCHASE).closedPeriods();
		assertThat(two).allSatisfy(period -> {
			assertThat(period.paymentTermBasis()).isEqualTo(PaymentTermBasis.MONTH_END);
			assertThat(period.dueDate()).isEqualTo(period.endDate().with(TemporalAdjusters.lastDayOfMonth()).plusDays(10));
		});
		var three = ledgers.load(3, PostpaidFlow.PURCHASE);
		assertThat(three.closedPeriods()).allSatisfy(period -> {
			assertThat(period.paymentTermBasis()).isEqualTo(PaymentTermBasis.INVOICE_DATE);
			assertThat(period.invoiceDate()).isNull();
			assertThat(period.dueDate()).isEqualTo(period.endDate().plusDays(7));
		});
		var latest = three.closedPeriods().getLast();
		assertThat(latest.status()).isEqualTo(PeriodStatus.UNPAID);
		assertThat(latest.dueState()).isEqualTo(DueState.DUE_SOON);
		assertThat(latest.daysUntilDue()).isEqualTo(2);
		assertThat(three.closedPeriods().getFirst().status()).isEqualTo(PeriodStatus.SETTLED);
	}

	@Test
	void clockMovesPeriodsAcrossDueSoonAndOverdue() {
		LocalDate latestDue = T.plusDays(12);
		clock.setDate(latestDue.minusDays(8));
		assertThat(latestOfSupplierOne().dueState()).isEqualTo(DueState.NORMAL);
		clock.setDate(latestDue.minusDays(7));
		assertThat(latestOfSupplierOne().dueState()).isEqualTo(DueState.DUE_SOON);
		assertThat(latestOfSupplierOne().daysUntilDue()).isEqualTo(7);

		clock.setDate(latestDue);
		var onDueDate = latestOfSupplierOne();
		assertThat(onDueDate.status()).isEqualTo(PeriodStatus.UNPAID);
		assertThat(onDueDate.dueState()).isEqualTo(DueState.DUE_SOON);
		assertThat(onDueDate.daysUntilDue()).isZero();

		clock.setDate(latestDue.plusDays(1));
		var ledger = ledgers.load(1, PostpaidFlow.PURCHASE);
		var overdue = ledger.closedPeriods().getLast();
		assertThat(overdue.status()).isEqualTo(PeriodStatus.OVERDUE);
		assertThat(overdue.dueState()).isEqualTo(DueState.OVERDUE);
		assertThat(overdue.daysUntilDue()).isEqualTo(-1);
		assertThat(ledgers.summary(ledger, overdue, ADMIN).availableActions()).containsExactly(UPDATE_CLOSING, RECORD_PAYMENT,
			VIEW_ACTIVITY);
		assertThat(ledgers.detail(ledger, overdue, ADMIN).progress()).isNull();
		assertThat(ledger.open().orElseThrow().endDate()).isEqualTo(latestDue.plusDays(1));

		var partial = ledger.closedPeriods().get(4);
		assertThat(partial.status()).isEqualTo(PeriodStatus.OVERDUE);
		var progress = ledgers.detail(ledger, partial, ADMIN).progress();
		assertThat(progress.isOverdue()).isTrue();
		assertThat(progress.paidPercent()).isEqualTo(50);
	}

	@Test
	void seededInstantsStayOnTheirBusinessDateAndNeverAfterNow() throws Exception {
		Instant justAfterMidnight = T.atTime(LocalTime.of(0, 0, 30)).atZone(PostpaidTestClock.ZONE).toInstant();
		clock.set(justAfterMidnight);
		mvc.perform(post(DEMO_RESET)).andExpect(status().isOk()).andExpect(jsonPath("$.data.today").value(T.toString()));
		for (String column : List.of("postpaid_purchase_order.ordered_at", "postpaid_period.closed_at", "postpaid_payment.paid_at",
			"postpaid_payment.recorded_at", "postpaid_document.uploaded_at", "postpaid_activity.occurred_at",
			"postpaid_notification.created_at")) {
			var parts = column.split("\\.");
			var latest = jdbc.queryForObject("SELECT MAX(" + parts[1] + ") FROM " + parts[0], java.time.LocalDateTime.class);
			assertThat(latest.toInstant(java.time.ZoneOffset.UTC)).as(column).isBeforeOrEqualTo(justAfterMidnight);
		}
		var ledger = ledgers.load(1, PostpaidFlow.PURCHASE);
		assertThat(ledger.openPurchaseOrders()).extracting(order -> PostpaidTestClock.today(order.orderedAt()))
			.containsExactly(T.minusDays(2), T.minusDays(1), T);
		assertThat(ledger.closedPeriods()).extracting(Period::status).containsExactly(PeriodStatus.SETTLED, PeriodStatus.SETTLED,
			PeriodStatus.OVERDUE, PeriodStatus.OVERDUE, PeriodStatus.PARTIALLY_PAID, PeriodStatus.UNPAID);
		assertThat(jdbc.queryForList("SELECT id FROM postpaid_activity ORDER BY occurred_at, id", Long.class)).isSorted();
		assertThat(jdbc.queryForList("SELECT id FROM postpaid_purchase_order ORDER BY ordered_at, id", Long.class)).isSorted();
	}

	@Test
	void supplierWithoutOrdersHasNoOpenPeriodAndQuietMonths() {
		var ledger = ledgers.load(4, PostpaidFlow.PURCHASE);
		assertThat(ledger.periods()).isEmpty();
		assertThat(ledger.open()).isEmpty();
		var months = ledgers.months(ledger, T.getYear());
		assertThat(months).extracting(PostpaidMonthSummaryDto::month).containsExactly(YearMonth.of(2026, 4), YearMonth.of(2026, 3),
			YearMonth.of(2026, 2), YearMonth.of(2026, 1));
		assertThat(months).allSatisfy(month -> {
			assertThat(month.status()).isEqualTo(MonthStatus.NO_TRANSACTION);
			assertThat(month.periodCount()).isZero();
			assertThat(month.totalAmount()).isZero();
		});
		assertThat(months.getFirst().isCurrentMonth()).isTrue();
		assertThat(ledgers.months(ledger, T.getYear() - 1)).hasSize(12).first()
			.satisfies(month -> assertThat(month.month()).isEqualTo(YearMonth.of(2025, 12)));
	}

	@Test
	void openPeriodWithoutOrdersIsListedWithoutActions() {
		jdbc.update("DELETE FROM postpaid_purchase_order WHERE supplier_id = 1 AND period_id IS NULL");
		var ledger = ledgers.load(1, PostpaidFlow.PURCHASE);
		var open = ledger.open().orElseThrow();
		assertThat(open.startDate()).isEqualTo(T.minusDays(2));
		assertThat(open.purchaseOrderCount()).isZero();
		assertThat(open.totalAmount()).isZero();
		assertThat(ledgers.summary(ledger, open, ADMIN).availableActions()).isEmpty();
		var detail = ledgers.detail(ledger, open, ADMIN);
		assertThat(detail.summary().id()).isNull();
		assertThat(detail.summary().isTentative()).isTrue();
		assertThat(detail.summary().closedBy()).isNull();
		assertThat(detail.summary().dueDate()).isNull();
		assertThat(detail.summary().daysUntilDue()).isNull();
		assertThat(detail.purchaseOrders()).isEmpty();
		assertThat(detail.progress()).isNull();
		var april = ledgers.month(ledger, YearMonth.from(T));
		assertThat(april.periodCount()).isEqualTo(3);
		assertThat(april.totalAmount()).isEqualTo(75_000_000);
		assertThat(ledger.periodsIn(YearMonth.from(T)).getLast().isTentative()).isTrue();
	}

	@Test
	void noOpenPeriodOnceClosedThroughToday() {
		jdbc.update("DELETE FROM postpaid_purchase_order WHERE supplier_id = 1 AND period_id IS NULL");
		long latestId = ledgers.load(1, PostpaidFlow.PURCHASE).closedPeriods().getLast().id();
		jdbc.update("UPDATE postpaid_period SET end_date = ? WHERE id = ?", T, latestId);
		var ledger = ledgers.load(1, PostpaidFlow.PURCHASE);
		assertThat(ledger.open()).isEmpty();
		assertThat(ledger.periodsIn(YearMonth.from(T))).noneMatch(Period::isTentative);
	}

	@Test
	void firstOpenPeriodStartsAtTheEarliestUnclosedOrderUpToToday() {
		jdbc.update("""
			INSERT INTO postpaid_supplier (id, code, name, branch_code, supplier_type, payment_method, payment_term_basis,
			    payment_term_days, ledger_version)
			VALUES (7, 'NCC-TS-07', 'Xăng dầu Gia Lâm', 'DEMO', 'purchase', 'postpaid', 'closingDate', 10, 1),
			       (8, 'NCC-TS-08', 'Xăng dầu Đông Anh', 'DEMO', 'purchase', 'postpaid', 'closingDate', 10, 1)
			""");
		insertOrder(7, "PO-TEST-0001", T.minusDays(3), 2_000_000);
		insertOrder(7, "PO-TEST-0002", T.plusDays(2), 3_000_000);
		insertOrder(8, "PO-TEST-0003", T.plusDays(1), 4_000_000);

		var withPastOrder = ledgers.load(7, PostpaidFlow.PURCHASE);
		var open = withPastOrder.open().orElseThrow();
		assertThat(withPastOrder.closedPeriods()).isEmpty();
		assertThat(open.startDate()).isEqualTo(T.minusDays(3));
		assertThat(open.purchaseOrderCount()).isEqualTo(1);
		assertThat(open.totalAmount()).isEqualTo(2_000_000);
		assertThat(ledgers.summary(withPastOrder, open, CLOSER).availableActions()).containsExactly(CLOSE);

		assertThat(ledgers.load(8, PostpaidFlow.PURCHASE).open()).isEmpty();
	}

	private void insertOrder(long supplierId, String code, LocalDate date, long amount) {
		jdbc.update("INSERT INTO postpaid_purchase_order (supplier_id, code, ordered_at, responsible_id, amount) VALUES (?, ?, ?, 1, ?)",
			supplierId, code, java.time.LocalDateTime.ofInstant(date.atTime(9, 0).atZone(PostpaidTestClock.ZONE).toInstant(),
				java.time.ZoneOffset.UTC),
			amount);
	}

	@Test
	void monthsFollowPeriodMonthsAndStatusPriority() {
		var ledger = ledgers.load(1, PostpaidFlow.PURCHASE);
		var months = ledgers.months(ledger, 2026);
		assertThat(months).extracting(PostpaidMonthSummaryDto::month).first().isEqualTo(YearMonth.of(2026, 4));
		var april = months.getFirst();
		assertThat(april.status()).isEqualTo(MonthStatus.IN_PROGRESS);
		assertThat(april.periodCount()).isEqualTo(3);
		assertThat(april.totalAmount()).isEqualTo(90_000_000);
		assertThat(april.isCurrentMonth()).isTrue();
		assertThat(months.get(1).status()).isEqualTo(MonthStatus.OVERDUE);
		assertThat(months.get(1).isCurrentMonth()).isFalse();
		assertThat(ledgers.month(ledger, YearMonth.from(T.minusDays(70))).status()).isEqualTo(MonthStatus.COMPLETED);
		assertThat(ledgers.month(ledger, YearMonth.from(T.minusDays(400))).status()).isEqualTo(MonthStatus.COMPLETED);
		assertThat(ledger.periodsIn(YearMonth.from(T))).extracting(Period::startDate).containsExactly(T.minusDays(29), T.minusDays(11),
			T.minusDays(2));
	}

	@Test
	void historyAndNotificationsAreFilledInAndOrdered() {
		var first = ledgers.load(1, PostpaidFlow.PURCHASE).closedPeriods().getFirst();
		String range = PostpaidTestClock.dayMonth(first.startDate()) + " – " + PostpaidTestClock.dayMonth(first.endDate());
		var history = activities.history(first.id());
		assertThat(history).extracting(activity -> activity.action()).containsExactly(MutationAction.RECORD_PAYMENT,
			MutationAction.RECORD_PAYMENT, MutationAction.CLOSE);
		assertThat(history).extracting(activity -> activity.content()).containsExactly("Đã ghi nhận thanh toán 25,000,000 đ — Lần 2",
			"Đã ghi nhận thanh toán 15,000,000 đ — Lần 1", "Đã chốt công nợ kỳ " + range);
		assertThat(history).extracting(activity -> activity.actor()).containsExactly(PAYER.ref(), PAYER.ref(), CLOSER.ref());
		assertThat(history.getFirst().metadata().paymentNo()).isEqualTo(2);
		assertThat(history.getFirst().metadata().amount()).isEqualTo(25_000_000);
		assertThat(history.getLast().metadata().paymentNo()).isNull();
		assertThat(history).extracting(activity -> activity.occurredAt()).isSortedAccordingTo(java.util.Comparator.reverseOrder());

		var inbox = notifications.inbox(PAYER, false);
		assertThat(inbox.unreadCount()).isZero();
		assertThat(inbox.items()).isNotEmpty().allSatisfy(item -> {
			assertThat(item.content()).doesNotContain("[", "]").startsWith("Nhà cung cấp ");
			assertThat(item.module()).isEqualTo("Cây dầu");
			assertThat(item.feature()).isEqualTo("Thanh toán trả sau");
			assertThat(item.actor()).isEqualTo(CLOSER.ref());
			assertThat(item.isRead()).isTrue();
		});
		assertThat(inbox.items().getLast().content()).isEqualTo("Nhà cung cấp Petrolimex Cầu Giấy vừa được chốt công nợ kỳ "
			+ PostpaidTestClock.dayMonth(first.startDate()) + "-" + PostpaidTestClock.dayMonth(first.endDate())
			+ " bởi Người chốt công nợ và đang chờ thanh toán.");
		assertThat(inbox.items()).extracting(item -> item.createdAt()).isSortedAccordingTo(java.util.Comparator.reverseOrder());
		var closerInbox = notifications.inbox(CLOSER, false);
		assertThat(closerInbox.items()).isNotEmpty().allSatisfy(item -> {
			assertThat(item.action()).isIn(MutationAction.RECORD_PAYMENT);
			assertThat(item.actor()).isEqualTo(PAYER.ref());
			assertThat(item.content()).endsWith(" bởi Người ghi nhận thanh toán.");
		});
		assertThat(notifications.inbox(VIEWER, false).items()).isEmpty();
		assertThat(notifications.inbox(PAYER, true).items()).isEmpty();
	}

	@Test
	void entriesWrittenAtTheSameInstantAreOrderedById() {
		var latest = periods.findById(ledgers.load(1, PostpaidFlow.PURCHASE).closedPeriods().getLast().id()).orElseThrow();
		var supplier = suppliers.findById(1, PostpaidFlow.PURCHASE).orElseThrow();
		var now = clock.instant();
		new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
			activities.recordClosing(MutationAction.UPDATE_CLOSING, latest, ADMIN, now);
			activities.recordPayment(MutationAction.RECORD_PAYMENT, latest, 1, 5_000_000, ADMIN, now);
			activities.recordPayment(MutationAction.UPDATE_PAYMENT, latest, 1, 6_000_000, ADMIN, now);
			notifications.notify(MutationAction.UPDATE_CLOSING, supplier, latest, ADMIN, now);
			notifications.notify(MutationAction.CLOSE, supplier, latest, ADMIN, now);
		});
		var history = activities.history(latest.id());
		assertThat(history).extracting(activity -> activity.content()).startsWith("Đã cập nhật ghi nhận thanh toán lần 1",
			"Đã ghi nhận thanh toán 5,000,000 đ — Lần 1", "Đã cập nhật kỳ chốt công nợ kỳ " + PostpaidTestClock.dayMonth(latest.startDate())
				+ " – " + PostpaidTestClock.dayMonth(latest.endDate()));
		assertThat(history.subList(0, 3)).extracting(activity -> activity.occurredAt()).containsOnly(now);
		assertThat(history.subList(0, 3)).extracting(activity -> activity.id()).isSortedAccordingTo(java.util.Comparator.reverseOrder());

		var inbox = notifications.inbox(PAYER, true);
		assertThat(inbox.unreadCount()).isEqualTo(2);
		assertThat(inbox.items()).extracting(item -> item.action()).containsExactly(MutationAction.CLOSE, MutationAction.UPDATE_CLOSING);
		assertThat(inbox.items().getLast().content()).contains("vừa được cập nhật công nợ kỳ").contains("bởi Quản trị viên");
		assertThat(inbox.items().getFirst().id()).isGreaterThan(inbox.items().getLast().id());
		assertThat(notifications.inbox(ADMIN, true).items()).isEmpty();
	}

	@Test
	void mutationResponseCombinesPeriodOpenPeriodAndMonths() throws Exception {
		long latestId = ledgers.load(1, PostpaidFlow.PURCHASE).closedPeriods().getLast().id();
		var response = ledgers.mutation(latestId, CLOSER, List.of(YearMonth.of(2026, 3), YearMonth.of(2026, 4), YearMonth.of(2026, 3)),
			"Đã cập nhật kỳ chốt công nợ thành công.");
		assertThat(response.period().summary().id()).isEqualTo(latestId);
		assertThat(response.openPeriod().isTentative()).isTrue();
		assertThat(response.openPeriod().version()).isEqualTo(1);
		assertThat(response.affectedMonths()).extracting(PostpaidMonthSummaryDto::month).containsExactly(YearMonth.of(2026, 4),
			YearMonth.of(2026, 3));

		var tree = json.readTree(json.writeValueAsString(response));
		var period = tree.get("period");
		assertThat(period.get("id").asLong()).isEqualTo(latestId);
		assertThat(period.has("summary")).isFalse();
		assertThat(period.get("isTentative").asBoolean()).isFalse();
		assertThat(period.get("month").asString()).isEqualTo("2026-04");
		assertThat(period.get("status").asString()).isEqualTo("unpaid");
		assertThat(period.get("dueState").asString()).isEqualTo("normal");
		assertThat(period.get("paymentTermBasis").asString()).isEqualTo("closingDate");
		assertThat(period.get("closedAt").asString()).endsWith("Z");
		assertThat(period.get("closedBy").get("username").asString()).isEqualTo("closer");
		assertThat(period.get("updatedBy").isNull()).isTrue();
		assertThat(period.get("dueDate").asString()).isEqualTo(T.plusDays(12).toString());
		assertThat(period.get("availableActions").get(0).asString()).isEqualTo("updateClosing");
		assertThat(period.get("documents").get(0).get("downloadUrl").asString()).startsWith("/api/fuel-management/v1/postpaid-payments/");
		assertThat(tree.get("openPeriod").get("id").isNull()).isTrue();
		assertThat(tree.get("openPeriod").get("status").asString()).isEqualTo("open");
		assertThat(tree.get("openPeriod").get("dueState").asString()).isEqualTo("none");
		assertThat(tree.get("affectedMonths").get(0).get("status").asString()).isEqualTo("inProgress");
		assertThat(tree.get("message").asString()).isEqualTo("Đã cập nhật kỳ chốt công nợ thành công.");
	}

	@Test
	void clockFixtureCanMoveTimeForward() {
		clock.advance(Duration.ofHours(25));
		assertThat(ledgers.load(1, PostpaidFlow.PURCHASE).today()).isEqualTo(T.plusDays(1));
	}

	private Period latestOfSupplierOne() {
		return ledgers.load(1, PostpaidFlow.PURCHASE).closedPeriods().getLast();
	}

	private List<List<PeriodAction>> actions(PostpaidLedger ledger, PostpaidActor actor) {
		return ledger.periods().stream().map(period -> ledgers.summary(ledger, period, actor).availableActions()).toList();
	}

	private long count(String table) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
	}

	/** Business content of every postpaid table without generated IDs, so two seeds can be compared. */
	private Map<String, List<Map<String, Object>>> snapshot() {
		return Map.of("supplier", jdbc.queryForList("SELECT * FROM postpaid_supplier ORDER BY id"),
			"employee", jdbc.queryForList("SELECT * FROM postpaid_employee ORDER BY id"),
			"order", jdbc.queryForList("""
				SELECT po.code, po.supplier_id, po.ordered_at, po.responsible_id, po.amount, period.start_date
				FROM postpaid_purchase_order po LEFT JOIN postpaid_period period ON period.id = po.period_id ORDER BY po.code
				"""),
			"period", jdbc.queryForList("""
				SELECT supplier_id, flow, start_date, end_date, period_month, total_amount, due_date, payment_term_basis,
				       payment_term_days, invoice_date, closed_by, closed_at, updated_by, updated_at, version
				FROM postpaid_period ORDER BY supplier_id, start_date
				"""),
			"payment", jdbc.queryForList("""
				SELECT period.supplier_id, period.start_date, payment.payment_no, payment.payment_type, payment.amount,
				       payment.paid_at, payment.recorded_by, payment.recorded_at
				FROM postpaid_payment payment JOIN postpaid_period period ON period.id = payment.period_id
				ORDER BY period.supplier_id, period.start_date, payment.payment_no
				"""),
			"document", jdbc.queryForList("""
				SELECT document.owner_id, document.file_name, document.content_type, document.file_size, document.uploaded_at,
				       period.start_date
				FROM postpaid_document document LEFT JOIN postpaid_period period ON period.id = document.period_id
				ORDER BY document.uploaded_at, document.file_name
				"""),
			"activity", jdbc.queryForList("""
				SELECT action_name, content, actor_id, occurred_at, start_date, end_date, payment_no, amount
				FROM postpaid_activity ORDER BY occurred_at, content
				"""),
			"notification", jdbc.queryForList("""
				SELECT recipient_id, action_name, content, supplier_id, actor_id, is_read, created_at
				FROM postpaid_notification ORDER BY created_at, recipient_id, content
				"""));
	}
}
