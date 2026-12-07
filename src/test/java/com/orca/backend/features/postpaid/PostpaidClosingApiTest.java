package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.DEMO_RESET;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.ADMIN;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.CLOSER;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.PAYER;
import static com.orca.backend.features.postpaid.service.PostpaidActorResolver.VIEWER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.orca.backend.features.postpaid.dto.MutationAction;
import com.orca.backend.features.postpaid.dto.PostpaidActivityDto;
import com.orca.backend.features.postpaid.dto.PostpaidNotificationDto;
import com.orca.backend.features.postpaid.service.PostpaidActivityService;
import com.orca.backend.features.postpaid.service.PostpaidNotificationService;

import tools.jackson.databind.json.JsonMapper;

/**
 * Closing previews and saves of BE-3 against the seed at {@code T = 2026-04-15}: C1–C8, F3, E6 and the K8 check order. NCC 1's
 * latest period ends T−3 (orders T−8, T−5, T−3, 25,000,000, two statements) and its open period runs T−2…T (4, 5, 6 million).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidTestClock.Config.class)
@TestPropertySource(properties = "orca.postpaid.demo.reset-enabled=true")
class PostpaidClosingApiTest {

	private static final LocalDate T = PostpaidTestClock.today(PostpaidTestClock.DEFAULT_INSTANT);
	private static final String CLOSE_TOAST = "Đã chốt công nợ thành công.";
	private static final String UPDATE_TOAST = "Đã cập nhật kỳ chốt công nợ thành công.";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private PostpaidTestClock clock;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private PostpaidActivityService activities;
	@Autowired
	private PostpaidNotificationService notifications;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_closing_test");
	}

	@BeforeEach
	void resetDemo() throws Exception {
		clock.reset();
		mvc.perform(post(DEMO_RESET)).andExpect(status().isOk());
	}

	@Test
	void createPreviewFillsDatesOrdersTotalAndDueDateWithoutWriting() throws Exception {
		var before = snapshot();
		previewCreate(1, null, "closer").andExpect(status().isOk()).andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.mode").value("create")).andExpect(jsonPath("$.data.periodId").value(nullValue()))
			.andExpect(jsonPath("$.data.supplierId").value(1)).andExpect(jsonPath("$.data.flow").value("purchase"))
			.andExpect(jsonPath("$.data.version").value(1)).andExpect(jsonPath("$.data.startDate").value(day(-2)))
			.andExpect(jsonPath("$.data.endDate").value(day(0))).andExpect(jsonPath("$.data.minEndDate").value(day(-2)))
			.andExpect(jsonPath("$.data.maxEndDate").value(day(0))).andExpect(jsonPath("$.data.paymentTermBasis").value("closingDate"))
			.andExpect(jsonPath("$.data.paymentTermDays").value(15)).andExpect(jsonPath("$.data.invoiceDate").value(nullValue()))
			.andExpect(jsonPath("$.data.dueDate").value(day(15))).andExpect(jsonPath("$.data.purchaseOrderCount").value(3))
			.andExpect(jsonPath("$.data.purchaseOrders.length()").value(3))
			.andExpect(jsonPath("$.data.purchaseOrders[0].responsible.fullName").isString())
			.andExpect(jsonPath("$.data.totalAmount").value(15_000_000)).andExpect(jsonPath("$.data.documents.length()").value(0));
		previewCreate(1, day(-1), "admin").andExpect(status().isOk()).andExpect(jsonPath("$.data.endDate").value(day(-1)))
			.andExpect(jsonPath("$.data.purchaseOrderCount").value(2)).andExpect(jsonPath("$.data.totalAmount").value(9_000_000))
			.andExpect(jsonPath("$.data.dueDate").value(day(14)));
		previewCreate(1, "", "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.endDate").value(day(0)));
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void previewDueDateFollowsTheSupplierTermsAndAnEmptyRangeIsStillValid() throws Exception {
		previewCreate(2, null, "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.paymentTermBasis").value("monthEnd"))
			.andExpect(jsonPath("$.data.dueDate").value(T.with(TemporalAdjusters.lastDayOfMonth()).plusDays(10).toString()));
		previewCreate(3, null, "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.paymentTermBasis").value("invoiceDate"))
			.andExpect(jsonPath("$.data.invoiceDate").value(nullValue())).andExpect(jsonPath("$.data.dueDate").value(day(7)));
		// NCC 2's open period starts at T−44, its first open order is at T−20 (K8).
		previewCreate(2, day(-44), "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.startDate").value(day(-44)))
			.andExpect(jsonPath("$.data.purchaseOrders.length()").value(0)).andExpect(jsonPath("$.data.purchaseOrderCount").value(0))
			.andExpect(jsonPath("$.data.totalAmount").value(0))
			.andExpect(jsonPath("$.data.dueDate").value(T.minusDays(44).with(TemporalAdjusters.lastDayOfMonth()).plusDays(10).toString()));
	}

	@Test
	void previewChecksGuardsAndEndDateLikeASave() throws Exception {
		var before = snapshot();
		fieldError(previewCreate(1, day(-3), "closer"), 400, "Postpaid.EndDateBeforeStartDate", "endDate")
			.andExpect(jsonPath("$.message").value("Ngày kết thúc không được trước ngày bắt đầu."))
			.andExpect(jsonPath("$.fieldErrors.endDate[0].metadata.startDate").value(day(-2)));
		fieldError(previewCreate(1, day(1), "closer"), 400, "Postpaid.EndDateAfterToday", "endDate")
			.andExpect(jsonPath("$.fieldErrors.endDate[0].metadata.maxEndDate").value(day(0)));
		fieldError(previewCreate(1, "15/04/2026", "closer"), 400, "Validation.Failed", "endDate");
		error(previewCreate(4, null, "closer"), 409, "Postpaid.NothingToClose");
		error(previewCreate(5, null, "closer"), 404, "Postpaid.SupplierNotFound");
		error(previewCreate(99, null, "closer"), 404, "Postpaid.SupplierNotFound");
		fieldError(mvc.perform(get(PostpaidApiContract.BASE + "/suppliers/1/closings/preview").param("flow", "external-supply")), 400,
			"Postpaid.FlowNotSupported", "flow");
		for (String actor : List.of("payer", "viewer")) {
			error(previewCreate(1, null, actor), 403, "AuthZ.PermissionMissing");
			error(previewUpdate(latestPeriodId(1), null, actor), 403, "AuthZ.PermissionMissing");
		}
		error(previewCreate(4, day(5), "viewer"), 403, "AuthZ.PermissionMissing");
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void createChecksInContractOrderAndRejectedSavesWriteNothing() throws Exception {
		var before = snapshot();
		fieldError(create(1, "{\"endDate\":\"" + day(0) + "\"}", "closer"), 400, "Validation.Failed", "version");
		error(create(1, "{", "closer"), 400, "Validation.Failed");
		error(create(4, body(99, null, null), "closer"), 409, "Postpaid.NothingToClose");
		error(create(1, body(2, null, null), "closer"), 409, "Postpaid.VersionConflict");
		fieldError(create(1, body(1, null, null), "closer"), 400, "Postpaid.EndDateRequired", "endDate")
			.andExpect(jsonPath("$.message").value("Vui lòng chọn ngày kết thúc."));
		fieldError(create(1, body(1, day(-3), null), "closer"), 400, "Postpaid.EndDateBeforeStartDate", "endDate")
			.andExpect(jsonPath("$.fieldErrors.endDate[0].metadata.startDate").value(day(-2)));
		fieldError(create(1, body(1, day(1), null), "closer"), 400, "Postpaid.EndDateAfterToday", "endDate")
			.andExpect(jsonPath("$.fieldErrors.endDate[0].metadata.maxEndDate").value(day(0)));
		fieldError(create(2, body(1, day(-44), null), "closer"), 400, "Postpaid.NoPurchaseOrders", "endDate");
		fieldError(create(1, body(1, day(0), List.of(999_999L)), "closer"), 404, "Postpaid.DocumentNotFound", "documentIds");
		error(create(1, body(1, day(0), null), "payer"), 403, "AuthZ.PermissionMissing");
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void createClosesTheOpenPeriodAndOpensTheNextOne() throws Exception {
		var result = create(1, body(1, day(-1), null), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.message").value(CLOSE_TOAST)).andExpect(jsonPath("$.data.period.status").value("unpaid"))
			.andExpect(jsonPath("$.data.period.isTentative").value(false)).andExpect(jsonPath("$.data.period.version").value(1))
			.andExpect(jsonPath("$.data.period.startDate").value(day(-2))).andExpect(jsonPath("$.data.period.endDate").value(day(-1)))
			.andExpect(jsonPath("$.data.period.month").value("2026-04"))
			.andExpect(jsonPath("$.data.period.purchaseOrderCount").value(2))
			.andExpect(jsonPath("$.data.period.totalAmount").value(9_000_000))
			.andExpect(jsonPath("$.data.period.dueDate").value(day(14)))
			.andExpect(jsonPath("$.data.period.paymentTermBasis").value("closingDate"))
			.andExpect(jsonPath("$.data.period.closedAt").value("2026-04-15T03:00:00Z"))
			.andExpect(jsonPath("$.data.period.closedBy.username").value("closer"))
			.andExpect(jsonPath("$.data.period.updatedBy").value(nullValue()))
			.andExpect(jsonPath("$.data.period.availableActions", contains("updateClosing", "viewActivity")))
			.andExpect(jsonPath("$.data.openPeriod.status").value("open")).andExpect(jsonPath("$.data.openPeriod.startDate").value(day(0)))
			.andExpect(jsonPath("$.data.openPeriod.purchaseOrderCount").value(1))
			.andExpect(jsonPath("$.data.openPeriod.totalAmount").value(6_000_000))
			.andExpect(jsonPath("$.data.openPeriod.version").value(2))
			.andExpect(jsonPath("$.data.affectedMonths[*].month", contains("2026-04")))
			.andExpect(jsonPath("$.data.affectedMonths[0].totalAmount").value(90_000_000));
		long periodId = number(result, "$.data.period.id");

		var history = activities.history(periodId);
		assertThat(history).extracting(PostpaidActivityDto::action).containsExactly(MutationAction.CLOSE);
		assertThat(history.getFirst().content()).isEqualTo("Đã chốt công nợ kỳ 13/04 – 14/04");
		assertThat(history.getFirst().actor().username()).isEqualTo("closer");
		String sentence = "Nhà cung cấp Petrolimex Cầu Giấy vừa được chốt công nợ kỳ 13/04-14/04 bởi Người chốt công nợ và đang chờ thanh toán.";
		for (var recipient : List.of(ADMIN, PAYER)) {
			var inbox = notifications.inbox(recipient, true).items();
			assertThat(inbox).extracting(PostpaidNotificationDto::content).containsExactly(sentence);
			assertThat(inbox.getFirst().periodId()).isEqualTo(periodId);
			assertThat(inbox.getFirst().module()).isEqualTo("Cây dầu");
		}
		assertThat(notifications.inbox(CLOSER, true).items()).isEmpty();
		assertThat(notifications.inbox(VIEWER, true).items()).isEmpty();

		error(create(1, body(1, day(0), null), "closer"), 409, "Postpaid.VersionConflict");
		previewCreate(1, null, "closer").andExpect(jsonPath("$.data.version").value(2))
			.andExpect(jsonPath("$.data.startDate").value(day(0)));
	}

	@Test
	void closingEverythingLeavesNothingToCloseBeforeTheVersion() throws Exception {
		create(1, body(1, day(0), null), "admin").andExpect(status().isOk()).andExpect(jsonPath("$.data.openPeriod").value(nullValue()));
		error(previewCreate(1, null, "closer"), 409, "Postpaid.NothingToClose");
		error(create(1, body(2, day(0), null), "closer"), 409, "Postpaid.NothingToClose");
		error(create(1, body(1, null, null), "closer"), 409, "Postpaid.NothingToClose");
		assertThat(notifications.inbox(PAYER, true).items()).hasSize(1);
		assertThat(notifications.inbox(ADMIN, true).items()).isEmpty();
	}

	@Test
	void aLateClosingGetsItsStatusFromTheDueDateAtOnce() throws Exception {
		// NCC 2: monthEnd + 10 days; closing at T−20 (2026-03-26) is due 2026-04-10, before T.
		create(2, body(1, day(-20), null), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.month").value("2026-03")).andExpect(jsonPath("$.data.period.dueDate").value("2026-04-10"))
			.andExpect(jsonPath("$.data.period.status").value("overdue")).andExpect(jsonPath("$.data.period.dueState").value("overdue"))
			.andExpect(jsonPath("$.data.affectedMonths[*].month", contains("2026-04", "2026-03")))
			.andExpect(jsonPath("$.data.affectedMonths[1].status").value("overdue"));
	}

	@Test
	void updatePreviewKeepsTheStartDateAndTheAttachedDocuments() throws Exception {
		long periodId = latestPeriodId(1);
		var before = snapshot();
		previewUpdate(periodId, null, "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.mode").value("update"))
			.andExpect(jsonPath("$.data.periodId").value(periodId)).andExpect(jsonPath("$.data.version").value(1))
			.andExpect(jsonPath("$.data.startDate").value(day(-11))).andExpect(jsonPath("$.data.endDate").value(day(-3)))
			.andExpect(jsonPath("$.data.minEndDate").value(day(-11))).andExpect(jsonPath("$.data.maxEndDate").value(day(0)))
			.andExpect(jsonPath("$.data.dueDate").value(day(12))).andExpect(jsonPath("$.data.purchaseOrderCount").value(3))
			.andExpect(jsonPath("$.data.totalAmount").value(25_000_000)).andExpect(jsonPath("$.data.documents.length()").value(2))
			.andExpect(jsonPath("$.data.documents[0].downloadUrl").isString());
		previewUpdate(periodId, day(-1), "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.purchaseOrderCount").value(5))
			.andExpect(jsonPath("$.data.totalAmount").value(34_000_000)).andExpect(jsonPath("$.data.dueDate").value(day(14)));
		previewUpdate(periodId, day(-5), "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.purchaseOrderCount").value(2))
			.andExpect(jsonPath("$.data.totalAmount").value(18_000_000));
		previewUpdate(periodId, day(-11), "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.purchaseOrderCount").value(0))
			.andExpect(jsonPath("$.data.totalAmount").value(0));
		fieldError(previewUpdate(periodId, day(-12), "closer"), 400, "Postpaid.EndDateBeforeStartDate", "endDate");
		fieldError(previewUpdate(periodId, day(1), "closer"), 400, "Postpaid.EndDateAfterToday", "endDate");
		error(previewUpdate(99_999, null, "closer"), 404, "Postpaid.PeriodNotFound");
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void extendingAClosingPullsOrdersFromTheOpenPeriod() throws Exception {
		long periodId = latestPeriodId(1);
		var documents = documentIds(periodId);
		update(periodId, body(1, day(-1), documents), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.message").value(UPDATE_TOAST)).andExpect(jsonPath("$.data.period.id").value(periodId))
			.andExpect(jsonPath("$.data.period.startDate").value(day(-11))).andExpect(jsonPath("$.data.period.endDate").value(day(-1)))
			.andExpect(jsonPath("$.data.period.purchaseOrderCount").value(5))
			.andExpect(jsonPath("$.data.period.totalAmount").value(34_000_000))
			.andExpect(jsonPath("$.data.period.dueDate").value(day(14))).andExpect(jsonPath("$.data.period.version").value(2))
			.andExpect(jsonPath("$.data.period.closedAt").value(T.minusDays(2).atTime(10, 0).atZone(PostpaidTestClock.ZONE).toInstant()
				.toString()))
			.andExpect(jsonPath("$.data.period.closedBy.username").value("closer"))
			.andExpect(jsonPath("$.data.period.updatedBy.username").value("closer"))
			.andExpect(jsonPath("$.data.period.updatedAt").value("2026-04-15T03:00:00Z"))
			.andExpect(jsonPath("$.data.period.documentCount").value(2))
			.andExpect(jsonPath("$.data.openPeriod.startDate").value(day(0)))
			.andExpect(jsonPath("$.data.openPeriod.purchaseOrderCount").value(1)).andExpect(jsonPath("$.data.openPeriod.version").value(2))
			.andExpect(jsonPath("$.data.affectedMonths[*].month", contains("2026-04")));

		var history = activities.history(periodId);
		assertThat(history).extracting(PostpaidActivityDto::action).containsExactly(MutationAction.UPDATE_CLOSING, MutationAction.CLOSE);
		assertThat(history.getFirst().content()).isEqualTo("Đã cập nhật kỳ chốt công nợ kỳ 04/04 – 14/04");
		String sentence = "Nhà cung cấp Petrolimex Cầu Giấy vừa được cập nhật công nợ kỳ 04/04-14/04 bởi Người chốt công nợ và đang chờ thanh toán.";
		for (var recipient : List.of(ADMIN, PAYER)) {
			assertThat(notifications.inbox(recipient, true).items()).extracting(PostpaidNotificationDto::content).containsExactly(sentence);
		}
		assertThat(notifications.inbox(CLOSER, true).items()).isEmpty();
	}

	@Test
	void shorteningThenExtendingAgainReturnsTheSameTotals() throws Exception {
		long periodId = latestPeriodId(1);
		var documents = documentIds(periodId);
		var shortened = update(periodId, body(1, day(-5), documents), "admin").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.endDate").value(day(-5))).andExpect(jsonPath("$.data.period.purchaseOrderCount").value(2))
			.andExpect(jsonPath("$.data.period.totalAmount").value(18_000_000))
			.andExpect(jsonPath("$.data.period.dueDate").value(day(10)))
			.andExpect(jsonPath("$.data.openPeriod.startDate").value(day(-4)))
			.andExpect(jsonPath("$.data.openPeriod.purchaseOrderCount").value(4))
			.andExpect(jsonPath("$.data.openPeriod.totalAmount").value(22_000_000));
		assertThat(notifications.inbox(PAYER, true).items()).extracting(PostpaidNotificationDto::content)
			.containsExactly(
				"Nhà cung cấp Petrolimex Cầu Giấy vừa được cập nhật công nợ kỳ 04/04-10/04 bởi Quản trị viên và đang chờ thanh toán.");
		assertThat(notifications.inbox(ADMIN, true).items()).isEmpty();
		assertThat(notifications.inbox(CLOSER, true).items()).isEmpty();
		int version = (int) number(shortened, "$.data.period.version");
		mvc.perform(get(PostpaidApiContract.BASE + "/suppliers/1/closings/preview")).andExpect(jsonPath("$.data.startDate").value(day(-4)));

		update(periodId, body(version, day(-3), documents), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.purchaseOrderCount").value(3))
			.andExpect(jsonPath("$.data.period.totalAmount").value(25_000_000)).andExpect(jsonPath("$.data.period.version").value(3))
			.andExpect(jsonPath("$.data.openPeriod.startDate").value(day(-2)))
			.andExpect(jsonPath("$.data.openPeriod.purchaseOrderCount").value(3))
			.andExpect(jsonPath("$.data.openPeriod.totalAmount").value(15_000_000));
		assertThat(activities.history(periodId)).extracting(PostpaidActivityDto::content).containsExactly(
			"Đã cập nhật kỳ chốt công nợ kỳ 04/04 – 12/04", "Đã cập nhật kỳ chốt công nợ kỳ 04/04 – 10/04",
			"Đã chốt công nợ kỳ 04/04 – 12/04");
		assertThat(jdbc.queryForObject("SELECT ledger_version FROM postpaid_supplier WHERE id = 1", Integer.class)).isEqualTo(3);
	}

	@Test
	void reClosingIntoAnotherMonthListsEveryChangedMonth() throws Exception {
		// NCC 2's latest period runs T−49…T−45 (2026-02-25…2026-03-01) with orders at T−48 and T−45; it is overdue without payments.
		long periodId = latestPeriodId(2);
		update(periodId, body(1, day(-48), List.of()), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.month").value("2026-02")).andExpect(jsonPath("$.data.period.purchaseOrderCount").value(1))
			.andExpect(jsonPath("$.data.period.dueDate").value("2026-03-10"))
			.andExpect(jsonPath("$.data.openPeriod.startDate").value(day(-47)))
			.andExpect(jsonPath("$.data.openPeriod.purchaseOrderCount").value(5))
			.andExpect(jsonPath("$.data.affectedMonths[*].month", contains("2026-04", "2026-03", "2026-02")));
	}

	@Test
	void onlyTheLatestClosedPeriodWithoutPaymentsCanBeEditedEvenWhenOverdue() throws Exception {
		var before = snapshot();
		for (int end : List.of(-12, -45)) {
			long periodId = periodId(1, T.plusDays(end));
			error(previewUpdate(periodId, null, "closer"), 409, "Postpaid.PeriodNotEditable")
				.andExpect(
					jsonPath("$.message").value("Chỉ được chỉnh sửa kỳ chốt liền trước kỳ chưa chốt và chưa có lần thanh toán nào."));
			error(update(periodId, body(1, day(end), List.of()), "closer"), 409, "Postpaid.PeriodNotEditable");
			error(update(periodId, body(99, null, List.of(999_999L)), "closer"), 409, "Postpaid.PeriodNotEditable");
		}
		error(update(99_999, body(1, day(0), List.of()), "closer"), 404, "Postpaid.PeriodNotFound");
		assertThat(snapshot()).isEqualTo(before);

		long overdue = latestPeriodId(2);
		previewUpdate(overdue, null, "closer").andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));
		update(overdue, body(1, day(-45), List.of()), "closer").andExpect(status().isOk())
			.andExpect(jsonPath("$.data.period.status").value("overdue")).andExpect(jsonPath("$.data.period.version").value(2))
			.andExpect(jsonPath("$.data.period.availableActions", hasItem("updateClosing")));
	}

	@Test
	void updateChecksVersionBeforeDatesAndAStaleVersionWritesNothing() throws Exception {
		long periodId = latestPeriodId(1);
		var documents = documentIds(periodId);
		fieldError(update(periodId, "{\"version\":1,\"endDate\":\"" + day(-3) + "\"}", "closer"), 400, "Validation.Failed",
			"documentIds");
		fieldError(update(periodId, "{\"endDate\":\"" + day(-3) + "\",\"documentIds\":[]}", "closer"), 400, "Validation.Failed",
			"version");
		error(update(periodId, body(2, day(5), documents), "closer"), 409, "Postpaid.VersionConflict");
		fieldError(update(periodId, body(1, null, documents), "closer"), 400, "Postpaid.EndDateRequired", "endDate");
		fieldError(update(periodId, body(1, day(-11), documents), "closer"), 400, "Postpaid.NoPurchaseOrders", "endDate");

		update(periodId, body(1, day(-3), documents), "closer").andExpect(status().isOk());
		var before = snapshot();
		error(update(periodId, body(1, day(-1), List.of()), "closer"), 409, "Postpaid.VersionConflict");
		assertThat(snapshot()).isEqualTo(before);
		error(create(1, body(1, day(0), null), "closer"), 409, "Postpaid.VersionConflict");
		assertThat(activities.history(periodId)).hasSize(2);
	}

	@Test
	void aRejectedUpdateKeepsOrdersDocumentsVersionAndHistory() throws Exception {
		long periodId = latestPeriodId(1);
		var documents = documentIds(periodId);
		var before = snapshot();
		fieldError(update(periodId, body(1, day(-5), List.of(documents.getFirst(), 999_999L)), "closer"), 404,
			"Postpaid.DocumentNotFound", "documentIds")
			.andExpect(jsonPath("$.fieldErrors.documentIds[0].metadata.documentId").value(999_999));
		long otherPeriod = periodId(3, T.minusDays(5));
		jdbc.update("INSERT INTO postpaid_document (owner_id, period_id, file_name, content_type, file_size, content_bytes, uploaded_at)"
			+ " VALUES (2, ?, 'khac.pdf', 'application/pdf', 1, X'25', ?)", otherPeriod, java.sql.Timestamp.valueOf("2026-04-10 01:00:00"));
		long foreign = jdbc.queryForObject("SELECT MAX(id) FROM postpaid_document", Long.class);
		before = snapshot();
		fieldError(update(periodId, body(1, day(-5), List.of(foreign)), "closer"), 409, "Postpaid.DocumentAlreadyAttached", "documentIds");
		assertThat(snapshot()).isEqualTo(before);
		assertThat(activities.history(periodId)).hasSize(1);
		assertThat(notifications.inbox(PAYER, true).items()).isEmpty();
	}

	private ResultActions previewCreate(long supplierId, String endDate, String actor) throws Exception {
		var request = get(PostpaidApiContract.BASE + "/suppliers/" + supplierId + "/closings/preview").param("flow", "purchase")
			.header(ACTOR_HEADER, actor);
		return mvc.perform(endDate == null ? request : request.param("endDate", endDate));
	}

	private ResultActions previewUpdate(long periodId, String endDate, String actor) throws Exception {
		var request = get(PostpaidApiContract.BASE + "/periods/" + periodId + "/closing/preview").header(ACTOR_HEADER, actor);
		return mvc.perform(endDate == null ? request : request.param("endDate", endDate));
	}

	private ResultActions create(long supplierId, String content, String actor) throws Exception {
		return mvc.perform(post(PostpaidApiContract.BASE + "/suppliers/" + supplierId + "/closings").param("flow", "purchase")
			.header(ACTOR_HEADER, actor).contentType(MediaType.APPLICATION_JSON).content(content));
	}

	private ResultActions update(long periodId, String content, String actor) throws Exception {
		return mvc.perform(put(PostpaidApiContract.BASE + "/periods/" + periodId + "/closing").header(ACTOR_HEADER, actor)
			.contentType(MediaType.APPLICATION_JSON).content(content));
	}

	private String body(int version, String endDate, List<Long> documentIds) {
		Map<String, Object> body = new HashMap<>();
		body.put("version", version);
		if (endDate != null) {
			body.put("endDate", endDate);
		}
		if (documentIds != null) {
			body.put("documentIds", documentIds);
		}
		return json.writeValueAsString(body);
	}

	private static String day(int offset) {
		return T.plusDays(offset).toString();
	}

	private long periodId(long supplierId, LocalDate endDate) {
		return jdbc.queryForObject("SELECT id FROM postpaid_period WHERE supplier_id = ? AND end_date = ?", Long.class, supplierId,
			endDate);
	}

	private long latestPeriodId(long supplierId) {
		return jdbc.queryForObject("SELECT id FROM postpaid_period WHERE supplier_id = ? ORDER BY start_date DESC LIMIT 1", Long.class,
			supplierId);
	}

	private List<Long> documentIds(long periodId) {
		return jdbc.queryForList("SELECT id FROM postpaid_document WHERE period_id = ? ORDER BY uploaded_at, id", Long.class, periodId);
	}

	private Map<String, List<Map<String, Object>>> snapshot() {
		return Map.of("supplier", jdbc.queryForList("SELECT id, ledger_version FROM postpaid_supplier ORDER BY id"), "period",
			jdbc.queryForList("SELECT * FROM postpaid_period ORDER BY id"), "order",
			jdbc.queryForList("SELECT id, period_id FROM postpaid_purchase_order ORDER BY id"), "document",
			jdbc.queryForList("SELECT id, period_id FROM postpaid_document ORDER BY id"), "activity",
			jdbc.queryForList("SELECT id FROM postpaid_activity ORDER BY id"), "notification",
			jdbc.queryForList("SELECT id FROM postpaid_notification ORDER BY id"));
	}

	private static long number(ResultActions result, String path) throws Exception {
		Number value = JsonPath.read(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), path);
		return value.longValue();
	}

	private static ResultActions error(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.statusCode").value(status)).andExpect(jsonPath("$.errorCode").value(code));
	}

	private static ResultActions fieldError(ResultActions result, int status, String code, String field) throws Exception {
		return error(result, status, code).andExpect(jsonPath("$.fieldErrors." + field + "[0].code").value(code));
	}
}
