package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.DEMO_RESET;
import static com.orca.backend.features.postpaid.PostpaidApiContract.PERIOD_PAYMENT;
import static com.orca.backend.features.postpaid.PostpaidApiContract.PERIOD_PAYMENTS;
import static com.orca.backend.features.postpaid.PostpaidApiContract.PERIOD_PAYMENT_SUMMARY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.orca.backend.features.postpaid.dto.PostpaidFlow;
import com.orca.backend.features.postpaid.service.PostpaidActivityService;
import com.orca.backend.features.postpaid.service.PostpaidActorResolver;
import com.orca.backend.features.postpaid.service.PostpaidLedger.Period;
import com.orca.backend.features.postpaid.service.PostpaidLedgerService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Payment summary, recording and editing (BE-4): D1–D9 of the checklist, K7, K8, K12 and L4. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidTestClock.Config.class)
@TestPropertySource(properties = "orca.postpaid.demo.reset-enabled=true")
class PostpaidPaymentApiTest {

	private static final LocalDate T = PostpaidTestClock.today(PostpaidTestClock.DEFAULT_INSTANT);
	private static final String NOW = "2026-04-15T03:00:00Z";
	/** Seeded periods of supplier 1 by end date offset from {@code T}. */
	private static final int SETTLED_TWO_PAYMENTS = -400;
	private static final int SETTLED = -70;
	private static final int OVERDUE_UNPAID = -45;
	private static final int OVERDUE_PARTIAL = -30;
	private static final int PARTIAL_DUE_SOON = -12;
	private static final int UNPAID = -3;

	@Autowired
	private MockMvc mvc;
	@Autowired
	private PostpaidTestClock clock;
	@Autowired
	private PostpaidLedgerService ledgers;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@MockitoSpyBean
	private PostpaidActivityService activities;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_payment_test");
	}

	@BeforeEach
	void resetDemo() throws Exception {
		clock.reset();
		mvc.perform(post(DEMO_RESET)).andExpect(status().isOk());
	}

	@Test
	void createSummaryReturnsTotalsAndDefaults() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		summary(period.id(), null, "payer").andExpect(status().isOk()).andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.mode").value("create")).andExpect(jsonPath("$.data.periodId").value(period.id()))
			.andExpect(jsonPath("$.data.version").value(period.version()))
			.andExpect(jsonPath("$.data.startDate").value(period.startDate().toString()))
			.andExpect(jsonPath("$.data.endDate").value(T.plusDays(PARTIAL_DUE_SOON).toString()))
			.andExpect(jsonPath("$.data.totalAmount").value(50_000_000)).andExpect(jsonPath("$.data.paidBeforeAmount").value(25_000_000))
			.andExpect(jsonPath("$.data.remainingAmount").value(25_000_000)).andExpect(jsonPath("$.data.defaultType").value("partial"))
			.andExpect(jsonPath("$.data.defaultPaidAt").value(NOW)).andExpect(jsonPath("$.data.payment").value(nullValue()));
		summary(seeded(UNPAID).id(), null, "admin").andExpect(jsonPath("$.data.paidBeforeAmount").value(0))
			.andExpect(jsonPath("$.data.remainingAmount").value(25_000_000));
	}

	@Test
	void updateSummaryLeavesOutThePaymentBeingEdited() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		var latest = payments(period.id()).getFirst();
		summary(period.id(), latest.get("id").asLong(), "payer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.mode").value("update"))
			.andExpect(jsonPath("$.data.version").value(period.version())).andExpect(jsonPath("$.data.totalAmount").value(50_000_000))
			.andExpect(jsonPath("$.data.paidBeforeAmount").value(10_000_000))
			.andExpect(jsonPath("$.data.remainingAmount").value(40_000_000))
			.andExpect(jsonPath("$.data.defaultType").value("partial"))
			.andExpect(jsonPath("$.data.defaultPaidAt").value(latest.get("paidAt").asString()))
			.andExpect(jsonPath("$.data.payment.id").value(latest.get("id").asLong())).andExpect(jsonPath("$.data.payment.no").value(2))
			.andExpect(jsonPath("$.data.payment.type").value("partial")).andExpect(jsonPath("$.data.payment.amount").value(15_000_000))
			.andExpect(jsonPath("$.data.payment.paidAt").value(latest.get("paidAt").asString()));
		var settled = seeded(SETTLED);
		summary(settled.id(), payments(settled.id()).getFirst().get("id").asLong(), "admin").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.paidBeforeAmount").value(0)).andExpect(jsonPath("$.data.remainingAmount").value(30_000_000))
			.andExpect(jsonPath("$.data.payment.type").value("full"));
	}

	@Test
	void guardsOfTheSummaryFollowTheCheckOrder() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		var older = payments(period.id()).getLast().get("id").asLong();
		var elsewhere = payments(seeded(SETTLED).id()).getFirst().get("id").asLong();
		error(summary(seeded(SETTLED).id(), null, "payer"), 409, "Postpaid.PeriodNotPayable")
			.andExpect(jsonPath("$.message").value("Kỳ chốt công nợ đã tất toán, không thể ghi nhận thêm thanh toán."));
		error(summary(period.id(), older, "payer"), 409, "Postpaid.PaymentNotEditable");
		error(summary(period.id(), 999_999L, "payer"), 404, "Postpaid.PaymentNotFound");
		error(summary(period.id(), elsewhere, "payer"), 404, "Postpaid.PaymentNotFound");
		error(summary(999_999L, null, "payer"), 404, "Postpaid.PeriodNotFound");
		error(summary(999_999L, 999_999L, "payer"), 404, "Postpaid.PeriodNotFound");
		error(mvc.perform(get(PERIOD_PAYMENT_SUMMARY, period.id()).param("paymentId", "abc")), 400, "Validation.Failed");
	}

	@Test
	void everyRouteNeedsPayPermissionBeforeAnyOtherCheck() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		long latest = payments(period.id()).getFirst().get("id").asLong();
		var before = state(period.id());
		for (String actor : List.of("closer", "viewer", "ghost")) {
			error(summary(period.id(), null, actor), 403, "AuthZ.PermissionMissing");
			error(summary(period.id(), latest, actor), 403, "AuthZ.PermissionMissing");
			error(summary(999_999L, null, actor), 403, "AuthZ.PermissionMissing");
			error(record(period.id(), partial(period.version(), 1_000), actor), 403, "AuthZ.PermissionMissing");
			error(update(period.id(), latest, partial(period.version(), 1_000), actor), 403, "AuthZ.PermissionMissing");
			error(record(999_999L, partial(period.version(), 1_000), actor), 403, "AuthZ.PermissionMissing");
		}
		assertThat(state(period.id())).isEqualTo(before);
		for (String actor : List.of("admin", "payer")) {
			summary(period.id(), null, actor).andExpect(status().isOk());
		}
		mvc.perform(get(PERIOD_PAYMENT_SUMMARY, period.id())).andExpect(status().isOk());
	}

	@Test
	void partialPaymentOnUnpaidPeriodMakesItPartiallyPaid() throws Exception {
		var period = seeded(UNPAID);
		var data = data(record(period.id(), partial(period.version(), 5_000_000), "payer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.message").value("Đã ghi nhận thanh toán thành công."))
			.andExpect(jsonPath("$.data.period.status").value("partiallyPaid"))
			.andExpect(jsonPath("$.data.period.paidAmount").value(5_000_000))
			.andExpect(jsonPath("$.data.period.remainingAmount").value(20_000_000))
			.andExpect(jsonPath("$.data.period.paymentCount").value(1))
			.andExpect(jsonPath("$.data.period.version").value(period.version() + 1))
			.andExpect(jsonPath("$.data.period.updatedBy").value(nullValue()))
			.andExpect(jsonPath("$.data.period.progress.paidPercent").value(20))
			.andExpect(jsonPath("$.data.period.progress.isOverdue").value(false))
			.andExpect(jsonPath("$.data.period.availableActions", not(hasItem("updateClosing"))))
			.andExpect(jsonPath("$.data.period.availableActions", hasItem("recordPayment")))
			.andExpect(jsonPath("$.data.period.payments[0].no").value(1))
			.andExpect(jsonPath("$.data.period.payments[0].type").value("partial"))
			.andExpect(jsonPath("$.data.period.payments[0].amount").value(5_000_000))
			.andExpect(jsonPath("$.data.period.payments[0].paidAt").value(NOW))
			.andExpect(jsonPath("$.data.period.payments[0].recordedBy.username").value("payer"))
			.andExpect(jsonPath("$.data.period.payments[0].recordedAt").value(NOW))
			.andExpect(jsonPath("$.data.period.payments[0].updatedBy").value(nullValue()))
			.andExpect(jsonPath("$.data.period.payments[0].availableActions[0]").value("updatePayment")));
		expectMonthRecomputed(data, YearMonth.from(T.plusDays(UNPAID)));
		var history = activities.history(period.id());
		assertThat(history.getFirst().content()).isEqualTo("Đã ghi nhận thanh toán 5,000,000 đ — Lần 1");
		assertThat(history.getFirst().metadata().paymentNo()).isEqualTo(1);
		assertThat(history.getFirst().metadata().amount()).isEqualTo(5_000_000L);
		assertThat(history.getFirst().actor().username()).isEqualTo("payer");
		assertThat(history).hasSize(2);
	}

	@Test
	void fullPaymentStoresTheRemainingAmountAndSettles() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		var data = data(record(period.id(), body(period.version(), "full", 1, NOW), "payer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.payments[0].no").value(3))
			.andExpect(jsonPath("$.data.period.payments[0].type").value("full"))
			.andExpect(jsonPath("$.data.period.payments[0].amount").value(25_000_000))
			.andExpect(jsonPath("$.data.period.status").value("settled")).andExpect(jsonPath("$.data.period.dueState").value("normal"))
			.andExpect(jsonPath("$.data.period.remainingAmount").value(0))
			.andExpect(jsonPath("$.data.period.progress").value(nullValue()))
			.andExpect(jsonPath("$.data.period.availableActions", not(hasItem("recordPayment"))))
			.andExpect(jsonPath("$.data.period.availableActions", hasItem("updatePayment")))
			.andExpect(jsonPath("$.data.period.payments[1].availableActions").isEmpty()));
		expectMonthRecomputed(data, YearMonth.from(T.plusDays(PARTIAL_DUE_SOON)));
		var unpaid = seeded(UNPAID);
		record(unpaid.id(), body(unpaid.version(), "full", null, NOW), "admin").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.payments[0].amount").value(25_000_000));
		var overdue = seeded(OVERDUE_UNPAID);
		record(overdue.id(), body(overdue.version(), "full", new BigDecimal("1.5"), NOW), "admin").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.status").value("settled"));
	}

	@Test
	void overduePeriodStaysOverdueOnPartialAndSettlesOnFull() throws Exception {
		var period = seeded(OVERDUE_UNPAID);
		var first = data(record(period.id(), partial(period.version(), 5_000_000), "payer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.status").value("overdue"))
			.andExpect(jsonPath("$.data.period.progress.isOverdue").value(true))
			.andExpect(jsonPath("$.data.period.progress.paidAmount").value(5_000_000)));
		expectMonthRecomputed(first, YearMonth.from(T.plusDays(OVERDUE_UNPAID)));
		var second = data(record(period.id(), body(first.at("/period/version").asInt(), "full", null, NOW), "payer")
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.period.status").value("settled"))
			.andExpect(jsonPath("$.data.period.payments[0].amount").value(20_000_000)));
		expectMonthRecomputed(second, YearMonth.from(T.plusDays(OVERDUE_UNPAID)));
	}

	@Test
	void settledPeriodTakesNoNewPayment() throws Exception {
		for (int offset : List.of(SETTLED, SETTLED_TWO_PAYMENTS)) {
			var period = seeded(offset);
			var before = state(period.id());
			error(record(period.id(), partial(period.version(), 1), "payer"), 409, "Postpaid.PeriodNotPayable");
			error(record(period.id(), body(period.version() + 5, null, null, null), "payer"), 409, "Postpaid.PeriodNotPayable");
			assertThat(state(period.id())).isEqualTo(before);
		}
	}

	@Test
	void staleVersionIsAConflictAndCheckedBeforeTheFields() throws Exception {
		var period = seeded(UNPAID);
		record(period.id(), partial(period.version(), 1_000), "payer").andExpect(status().isOk());
		var before = state(period.id());
		error(record(period.id(), partial(period.version(), 1_000), "payer"), 409, "Postpaid.VersionConflict");
		error(record(period.id(), body(period.version(), null, null, null), "payer"), 409, "Postpaid.VersionConflict");
		assertThat(state(period.id())).isEqualTo(before);
		error(record(999_999L, partial(period.version(), 1_000), "payer"), 404, "Postpaid.PeriodNotFound");
	}

	@Test
	void bindingProblemsAreValidationFailed() throws Exception {
		var period = seeded(UNPAID);
		var before = state(period.id());
		fieldError(record(period.id(), body(null, "partial", 1_000, NOW), "payer"), "Validation.Failed", "version");
		error(mvc.perform(post(PERIOD_PAYMENTS, period.id()).contentType(MediaType.APPLICATION_JSON).content("{")), 400,
			"Validation.Failed");
		error(record(period.id(), body(period.version(), "partial", "1000", NOW), "payer"), 400, "Validation.Failed");
		error(record(period.id(), body(period.version(), "partial", true, NOW), "payer"), 400, "Validation.Failed");
		error(record(period.id(), body("abc", "partial", 1_000, NOW), "payer"), 400, "Validation.Failed");
		assertThat(state(period.id())).isEqualTo(before);
	}

	@Test
	void partialAmountIsRequiredWholePositiveSafeAndWithinTheRemainingAmount() throws Exception {
		var period = seeded(UNPAID);
		var before = state(period.id());
		fieldError(record(period.id(), body(period.version(), "partial", null, NOW), "payer"), "Postpaid.AmountRequired", "amount")
			.andExpect(jsonPath("$.message").value("Vui lòng nhập số tiền."));
		for (Object amount : List.<Object>of(0, -1, new BigDecimal("0.0"), -25_000_000)) {
			fieldError(record(period.id(), body(period.version(), "partial", amount, NOW), "payer"), "Postpaid.AmountNotPositive",
				"amount");
		}
		for (Object amount : List.<Object>of(new BigDecimal("1.5"), new BigDecimal("-1.5"), new BigDecimal("1000.001"),
			9_007_199_254_740_992L, new BigDecimal("-9007199254740992"), new BigDecimal("1e400"))) {
			fieldError(record(period.id(), body(period.version(), "partial", amount, NOW), "payer"), "Postpaid.AmountInvalid", "amount");
		}
		fieldError(record(period.id(), partial(period.version(), 25_000_001), "payer"), "Postpaid.AmountExceedsRemaining", "amount")
			.andExpect(jsonPath("$.message").value("Số tiền không được vượt quá số tiền còn phải trả."))
			.andExpect(jsonPath("$.fieldErrors.amount[0].metadata.remainingAmount").value(25_000_000));
		fieldError(record(period.id(), partial(period.version(), 9_007_199_254_740_991L), "payer"), "Postpaid.AmountExceedsRemaining",
			"amount");
		assertThat(state(period.id())).isEqualTo(before);
		record(period.id(), body(period.version(), "partial", new BigDecimal("1000.000"), NOW), "payer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.payments[0].amount").value(1_000));
	}

	@Test
	void typeAndPaidAtAreRequiredAndPaidAtIsNotAfterTheBackendNow() throws Exception {
		var period = seeded(UNPAID);
		var before = state(period.id());
		fieldError(record(period.id(), body(period.version(), null, 1_000, NOW), "payer"), "Postpaid.PaymentTypeRequired", "type");
		fieldError(record(period.id(), body(period.version(), "", 1_000, NOW), "payer"), "Postpaid.PaymentTypeRequired", "type");
		fieldError(record(period.id(), body(period.version(), "PARTIAL", 1_000, NOW), "payer"), "Validation.Failed", "type");
		fieldError(record(period.id(), body(period.version(), "partial", 1_000, null), "payer"), "Postpaid.PaidAtRequired", "paidAt")
			.andExpect(jsonPath("$.message").value("Vui lòng chọn thời gian thanh toán."));
		fieldError(record(period.id(), body(period.version(), "partial", 1_000, "2026-04-15T03:00:00.000001Z"), "payer"),
			"Postpaid.PaidAtInFuture", "paidAt");
		fieldError(record(period.id(), body(period.version(), "partial", 1_000, "2026-04-15T10:00:01+07:00"), "payer"),
			"Postpaid.PaidAtInFuture", "paidAt");
		for (String invalid : List.of("2026-04-15T10:00:00", "2026-04-15", "15/04/2026 10:00", "now")) {
			fieldError(record(period.id(), body(period.version(), "partial", 1_000, invalid), "payer"), "Validation.Failed", "paidAt");
		}
		record(period.id(), body(period.version(), null, null, null), "payer").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("Validation.Failed"))
			.andExpect(jsonPath("$.fieldErrors.type[0].code").value("Postpaid.PaymentTypeRequired"))
			.andExpect(jsonPath("$.fieldErrors.paidAt[0].code").value("Postpaid.PaidAtRequired"));
		record(period.id(), body(period.version(), "partial", 0, "2026-04-15T03:00:01Z"), "payer").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errorCode").value("Validation.Failed"))
			.andExpect(jsonPath("$.fieldErrors.amount[0].code").value("Postpaid.AmountNotPositive"))
			.andExpect(jsonPath("$.fieldErrors.paidAt[0].code").value("Postpaid.PaidAtInFuture"));
		assertThat(state(period.id())).isEqualTo(before);
	}

	@Test
	void paidAtTakesAnyOffsetAndIsReturnedInUtc() throws Exception {
		var period = seeded(UNPAID);
		int version = period.version();
		Map<String, String> sent = new LinkedHashMap<>();
		sent.put("2026-04-15T02:59:00Z", "2026-04-15T02:59:00Z");
		sent.put("2026-04-15T02:58:00+00:00", "2026-04-15T02:58:00Z");
		sent.put("2026-04-15T09:57:00+07:00", "2026-04-15T02:57:00Z");
		sent.put("2026-04-15T09:56:30.5+07:00", "2026-04-15T02:56:30.500Z");
		sent.put(NOW.replace("Z", "+00:00"), NOW);
		for (var entry : sent.entrySet()) {
			var data = data(record(period.id(), body(version, "partial", 1_000, entry.getKey()), "payer").andExpect(status().isOk()));
			assertThat(Instant.parse(data.at("/period/payments/0/paidAt").asString())).as(entry.getKey())
				.isEqualTo(Instant.parse(entry.getValue()));
			assertThat(data.at("/period/payments/0/paidAt").asString()).endsWith("Z");
			version = data.at("/period/version").asInt();
		}
	}

	@Test
	void raisingTheLatestPaymentToFullSettlesThePeriod() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		var latest = payments(period.id()).getFirst();
		clock.advance(Duration.ofMinutes(5));
		var data = data(update(period.id(), latest.get("id").asLong(), body(period.version(), "full", 1, NOW), "payer")
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.message").value("Đã cập nhật ghi nhận thanh toán thành công."))
			.andExpect(jsonPath("$.data.period.payments[0].id").value(latest.get("id").asLong()))
			.andExpect(jsonPath("$.data.period.payments[0].no").value(2))
			.andExpect(jsonPath("$.data.period.payments[0].type").value("full"))
			.andExpect(jsonPath("$.data.period.payments[0].amount").value(40_000_000))
			.andExpect(jsonPath("$.data.period.payments[0].paidAt").value(NOW))
			.andExpect(jsonPath("$.data.period.payments[0].recordedAt").value(latest.get("recordedAt").asString()))
			.andExpect(jsonPath("$.data.period.payments[0].updatedBy.username").value("payer"))
			.andExpect(jsonPath("$.data.period.payments[0].updatedAt").value("2026-04-15T03:05:00Z"))
			.andExpect(jsonPath("$.data.period.status").value("settled")).andExpect(jsonPath("$.data.period.paymentCount").value(2))
			.andExpect(jsonPath("$.data.period.updatedBy").value(nullValue()))
			.andExpect(jsonPath("$.data.period.version").value(period.version() + 1)));
		expectMonthRecomputed(data, YearMonth.from(T.plusDays(PARTIAL_DUE_SOON)));
		var history = activities.history(period.id());
		assertThat(history.getFirst().content()).isEqualTo("Đã cập nhật ghi nhận thanh toán lần 2");
		assertThat(history.getFirst().metadata().paymentNo()).isEqualTo(2);
		assertThat(history.getFirst().metadata().amount()).isEqualTo(40_000_000L);
	}

	@Test
	void loweringTheLatestPaymentOfASettledPeriodRecomputesItsStatus() throws Exception {
		var period = seeded(SETTLED);
		var latest = payments(period.id()).getFirst();
		var data = data(update(period.id(), latest.get("id").asLong(), partial(period.version(), 29_000_000), "payer")
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.period.paidAmount").value(29_000_000))
			.andExpect(jsonPath("$.data.period.status").value("overdue"))
			.andExpect(jsonPath("$.data.period.availableActions", hasItem("recordPayment"))));
		expectMonthRecomputed(data, YearMonth.from(T.plusDays(SETTLED)));
		var due = seeded(PARTIAL_DUE_SOON);
		update(due.id(), payments(due.id()).getFirst().get("id").asLong(), partial(due.version(), 1), "admin").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.status").value("partiallyPaid"))
			.andExpect(jsonPath("$.data.period.paidAmount").value(10_000_001));
	}

	@Test
	void updateChecksTheRemainingAmountWithoutThePaymentBeingEdited() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		long latest = payments(period.id()).getFirst().get("id").asLong();
		fieldError(update(period.id(), latest, partial(period.version(), 40_000_001), "payer"), "Postpaid.AmountExceedsRemaining",
			"amount").andExpect(jsonPath("$.fieldErrors.amount[0].metadata.remainingAmount").value(40_000_000));
		update(period.id(), latest, partial(period.version(), 40_000_000), "payer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.status").value("settled"));
	}

	@Test
	void onlyTheLatestPaymentOfThePeriodIsEditable() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		long older = payments(period.id()).getLast().get("id").asLong();
		long latest = payments(period.id()).getFirst().get("id").asLong();
		long elsewhere = payments(seeded(SETTLED).id()).getFirst().get("id").asLong();
		var before = state(period.id());
		error(update(period.id(), older, partial(period.version(), 1), "payer"), 409, "Postpaid.PaymentNotEditable")
			.andExpect(jsonPath("$.message").value("Chỉ được chỉnh sửa lần thanh toán mới nhất."));
		error(update(period.id(), older, partial(period.version() + 9, 1), "payer"), 409, "Postpaid.PaymentNotEditable");
		error(update(period.id(), 999_999L, partial(period.version(), 1), "payer"), 404, "Postpaid.PaymentNotFound");
		error(update(period.id(), elsewhere, partial(period.version(), 1), "payer"), 404, "Postpaid.PaymentNotFound");
		error(update(999_999L, latest, partial(period.version(), 1), "payer"), 404, "Postpaid.PeriodNotFound");
		error(update(period.id(), latest, partial(period.version() - 1, 1), "payer"), 409, "Postpaid.VersionConflict");
		error(update(period.id(), latest, body(period.version() - 1, null, null, null), "payer"), 409, "Postpaid.VersionConflict");
		error(update(seeded(UNPAID).id(), latest, partial(period.version(), 1), "payer"), 404, "Postpaid.PaymentNotFound");
		assertThat(state(period.id())).isEqualTo(before);
	}

	@Test
	void editingTheLatestPaymentToZeroIsRefusedAndChangesNothing() throws Exception {
		for (int offset : List.of(PARTIAL_DUE_SOON, SETTLED, OVERDUE_PARTIAL)) {
			var period = seeded(offset);
			var latest = payments(period.id()).getFirst();
			var detail = detailJson(period.id());
			var before = state(period.id());
			fieldError(update(period.id(), latest.get("id").asLong(),
				body(period.version(), "partial", 0, latest.get("paidAt").asString()), "payer"), "Postpaid.AmountNotPositive", "amount")
				.andExpect(jsonPath("$.message").value("Số tiền thanh toán phải lớn hơn 0."));
			assertThat(state(period.id())).as("T%d", offset).isEqualTo(before);
			assertThat(detailJson(period.id())).as("T%d", offset).isEqualTo(detail);
		}
	}

	@Test
	void failureAfterSavingRollsTheWholeMutationBack() throws Exception {
		var period = seeded(PARTIAL_DUE_SOON);
		long latest = payments(period.id()).getFirst().get("id").asLong();
		var before = state(period.id());
		// The activity bean requires a transaction even while it is being stubbed.
		new TransactionTemplate(transactionManager).executeWithoutResult(_ -> doThrow(new IllegalStateException("history store down"))
			.when(activities).recordPayment(any(), any(), anyInt(), anyLong(), any(), any()));
		error(record(period.id(), partial(period.version(), 1_000), "payer"), 500, "Postpaid.Unexpected");
		error(update(period.id(), latest, partial(period.version(), 1_000), "payer"), 500, "Postpaid.Unexpected");
		assertThat(state(period.id())).isEqualTo(before);
	}

	private Period seeded(int offset) {
		LocalDate endDate = T.plusDays(offset);
		return ledgers.load(1, PostpaidFlow.PURCHASE).closedPeriods().stream().filter(period -> period.endDate().equals(endDate))
			.findFirst().orElseThrow();
	}

	/** Payments of the period as the detail returns them, newest {@code no} first. */
	private List<JsonNode> payments(long periodId) {
		return detailJson(periodId).get("payments").valueStream().toList();
	}

	private JsonNode detailJson(long periodId) {
		var ledger = ledgers.loadForPeriod(periodId);
		return json.readTree(json.writeValueAsString(ledgers.detail(ledger, periodId, PostpaidActorResolver.PAYER)));
	}

	private void expectMonthRecomputed(JsonNode data, YearMonth month) {
		var expected = json.readTree(json.writeValueAsString(ledgers.month(ledgers.load(1, PostpaidFlow.PURCHASE), month)));
		assertThat(data.get("affectedMonths").valueStream().toList()).containsExactly(expected);
	}

	/** Rows a payment mutation may touch, so rejected calls can be checked to change nothing. */
	private Map<String, Object> state(long periodId) {
		return Map.of("period", jdbc.queryForList("SELECT * FROM postpaid_period WHERE id = ?", periodId),
			"payment", jdbc.queryForList("SELECT * FROM postpaid_payment WHERE period_id = ? ORDER BY id", periodId),
			"activity", jdbc.queryForList("SELECT * FROM postpaid_activity WHERE period_id = ? ORDER BY id", periodId),
			"notification", jdbc.queryForList("SELECT * FROM postpaid_notification ORDER BY id"));
	}

	private ResultActions summary(long periodId, Long paymentId, String actor) throws Exception {
		var request = get(PERIOD_PAYMENT_SUMMARY, periodId).header(ACTOR_HEADER, actor);
		return mvc.perform(paymentId == null ? request : request.param("paymentId", paymentId.toString()));
	}

	private ResultActions record(long periodId, String body, String actor) throws Exception {
		return send(post(PERIOD_PAYMENTS, periodId), body, actor);
	}

	private ResultActions update(long periodId, long paymentId, String body, String actor) throws Exception {
		return send(put(PERIOD_PAYMENT, periodId, paymentId), body, actor);
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String body, String actor) throws Exception {
		return mvc.perform(request.header(ACTOR_HEADER, actor).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private String partial(int version, long amount) {
		return body(version, "partial", amount, NOW);
	}

	/** JSON body; {@code null} values are left out of the object. */
	private String body(Object version, String type, Object amount, String paidAt) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("version", version);
		body.put("type", type);
		body.put("amount", amount);
		body.put("paidAt", paidAt);
		body.values().removeIf(value -> value == null);
		return json.writeValueAsString(body);
	}

	private JsonNode data(ResultActions result) throws Exception {
		return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
	}

	private static ResultActions error(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.statusCode").value(status)).andExpect(jsonPath("$.errorCode").value(code));
	}

	private static ResultActions fieldError(ResultActions result, String code, String field) throws Exception {
		return error(result, 400, code).andExpect(jsonPath("$.errorType").value("Validation"))
			.andExpect(jsonPath("$.fieldErrors." + field + "[0].code").value(code));
	}
}
