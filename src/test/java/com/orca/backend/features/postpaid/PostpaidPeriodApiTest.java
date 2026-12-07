package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.BASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.hamcrest.Matcher;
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
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Period reads of BE-2 (UC12.05.02, SC-08) on test data of this class only, with the demo seed off: B2, B3 (D22), B4, B8, B10,
 * B13 and E5. The clock fixture stands at 2026-04-15 10:00 in Viet Nam.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidTestClock.Config.class)
@TestPropertySource(properties = "orca.postpaid.demo.seed-enabled=false")
class PostpaidPeriodApiTest {

	private static final String P = BASE;
	private static final long NEVER_ORDERED = 11;
	private static final long ACTIVE = 12;
	private static final long CLOSED_TODAY = 13;
	private static final long EMPTY_OPEN = 14;
	private static final long PREPAID = 15;
	private static final long OVERDUE_PERIOD = 21;
	private static final long LATEST_PERIOD = 22;
	private static final long TODAY_PERIOD = 23;
	private static final Matcher<Object> ADMIN_REF = equalTo((Object) Map.of("id", 1, "username", "admin", "fullName", "Quản trị viên"));
	private static final Matcher<Object> CLOSER_REF = equalTo(
		(Object) Map.of("id", 2, "username", "closer", "fullName", "Người chốt công nợ"));
	private static final Matcher<Object> PAYER_REF = equalTo(
		(Object) Map.of("id", 3, "username", "payer", "fullName", "Người ghi nhận thanh toán"));

	@Autowired
	private MockMvc mvc;
	@Autowired
	private PostpaidTestClock clock;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private JsonMapper json;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_period_test");
	}

	@BeforeEach
	void fixture() {
		clock.reset();
		for (String table : List.of("notification", "activity", "payment", "document", "purchase_order", "period", "employee",
			"supplier")) {
			jdbc.update("DELETE FROM postpaid_" + table);
		}
		jdbc.update("""
			INSERT INTO postpaid_employee (id, code, full_name, avatar_url)
			VALUES (1, 'NV-T-01', 'Nguyễn Văn An', NULL), (2, 'NV-T-02', 'Trần Thị Bình', '/avatars/nv-t-02.png')
			""");
		supplier(NEVER_ORDERED, "postpaid", "closingDate", 10, 1);
		supplier(ACTIVE, "postpaid", "closingDate", 10, 4);
		supplier(CLOSED_TODAY, "postpaid", "closingDate", 10, 1);
		supplier(EMPTY_OPEN, "postpaid", "monthEnd", 15, 2);
		supplier(PREPAID, "prepaid", "closingDate", 10, 1);

		period(OVERDUE_PERIOD, ACTIVE, "2026-03-01", "2026-03-19", 20_000_000, "2026-03-29", "closingDate", 10, "2026-03-19T10:00:00Z",
			1L, "2026-03-20T01:00:00.5Z", 3);
		period(LATEST_PERIOD, ACTIVE, "2026-03-20", "2026-04-12", 7_000_000, "2026-05-05", "monthEnd", 5, "2026-04-12T10:15:00Z", null,
			null, 1);
		period(TODAY_PERIOD, CLOSED_TODAY, "2026-04-01", "2026-04-15", 6_000_000, "2026-04-25", "closingDate", 10,
			"2026-04-15T02:00:00Z", null, null, 1);
		period(24, EMPTY_OPEN, "2026-04-01", "2026-04-10", 9_000_000, "2026-05-15", "monthEnd", 15, "2026-04-10T09:00:00Z", null, null,
			1);

		order(31, ACTIVE, "PO-T-0003", "2026-03-05T02:00:00Z", 2, 8_000_000, OVERDUE_PERIOD);
		order(32, ACTIVE, "PO-T-0001", "2026-03-05T02:00:00Z", 1, 5_000_000, OVERDUE_PERIOD);
		order(33, ACTIVE, "PO-T-0002", "2026-03-02T09:30:00Z", 1, 7_000_000, OVERDUE_PERIOD);
		order(34, ACTIVE, "PO-T-0004", "2026-04-12T16:59:59Z", 1, 7_000_000, LATEST_PERIOD);
		order(35, ACTIVE, "PO-T-0005", "2026-04-12T17:00:00Z", 2, 2_000_000, null);
		order(36, ACTIVE, "PO-T-0006", "2026-04-15T01:00:00Z", 1, 3_000_000, null);
		order(37, ACTIVE, "PO-T-0007", "2026-04-15T17:00:00Z", 1, 4_000_000, null);
		order(38, CLOSED_TODAY, "PO-T-0008", "2026-04-03T03:00:00Z", 1, 6_000_000, TODAY_PERIOD);
		order(39, EMPTY_OPEN, "PO-T-0009", "2026-04-08T03:00:00Z", 1, 9_000_000, 24L);

		document(41, OVERDUE_PERIOD, "bang-ke-2.pdf", "application/pdf", "2026-03-19T09:00:00Z");
		document(42, OVERDUE_PERIOD, "bang-ke-1.pdf", "application/pdf", "2026-03-19T08:00:00Z");
		document(43, OVERDUE_PERIOD, "Bảng kê 3.png", "image/png", "2026-03-19T09:00:00Z");

		payment(51, 1, 5_000_000, "2026-03-25T01:30:00Z", 3, "2026-03-25T02:00:00.123456Z", 1L, "2026-03-26T03:00:00Z");
		payment(52, 2, 3_000_000, "2026-04-01T03:00:00Z", 1, "2026-04-01T03:00:00Z", null, null);

		activity(61, OVERDUE_PERIOD, "close", "Đã chốt công nợ kỳ 01/03 – 19/03", 2, "2026-03-19T10:00:00Z", null, null);
		activity(63, OVERDUE_PERIOD, "updatePayment", "Đã cập nhật ghi nhận thanh toán lần 1", 1, "2026-03-25T02:00:00.123456Z", 1,
			5_000_000L);
		activity(62, OVERDUE_PERIOD, "recordPayment", "Đã ghi nhận thanh toán 5,000,000 đ — Lần 1", 3, "2026-03-25T02:00:00.123456Z", 1,
			5_000_000L);
		activity(64, LATEST_PERIOD, "close", "Đã chốt công nợ kỳ 20/03 – 12/04", 2, "2026-04-12T10:15:00Z", null, null);
		activity(65, OVERDUE_PERIOD, "recordPayment", "Đã ghi nhận thanh toán 3,000,000 đ — Lần 2", 1, "2026-04-01T03:00:00Z", 2,
			3_000_000L);
		activity(66, OVERDUE_PERIOD, "updateClosing", "Đã cập nhật kỳ chốt công nợ kỳ 01/03 – 19/03", 1, "2026-03-20T01:00:00.5Z", null,
			null);
	}

	@Test
	void openPeriodIsBuiltFromUnclosedOrdersOfBusinessDatesUpToToday() throws Exception {
		read(openPeriod(ACTIVE, "admin")).andExpect(jsonPath("$.data.id").value(nullValue()))
			.andExpect(jsonPath("$.data.supplierId").value(ACTIVE)).andExpect(jsonPath("$.data.flow").value("purchase"))
			.andExpect(jsonPath("$.data.month").value("2026-04")).andExpect(jsonPath("$.data.status").value("open"))
			.andExpect(jsonPath("$.data.isTentative").value(true)).andExpect(jsonPath("$.data.startDate").value("2026-04-13"))
			.andExpect(jsonPath("$.data.endDate").value("2026-04-15")).andExpect(jsonPath("$.data.closedAt").value(nullValue()))
			.andExpect(jsonPath("$.data.closedBy").value(nullValue())).andExpect(jsonPath("$.data.totalAmount").value(5_000_000))
			.andExpect(jsonPath("$.data.paidAmount").value(0)).andExpect(jsonPath("$.data.remainingAmount").value(5_000_000))
			.andExpect(jsonPath("$.data.dueDate").value(nullValue())).andExpect(jsonPath("$.data.dueState").value("none"))
			.andExpect(jsonPath("$.data.daysUntilDue").value(nullValue())).andExpect(jsonPath("$.data.purchaseOrderCount").value(2))
			.andExpect(jsonPath("$.data.documentCount").value(0)).andExpect(jsonPath("$.data.paymentCount").value(0))
			.andExpect(jsonPath("$.data.version").value(4)).andExpect(jsonPath("$.data.availableActions", contains("close")))
			.andExpect(jsonPath("$.data.paymentTermBasis").value("closingDate")).andExpect(jsonPath("$.data.paymentTermDays").value(10))
			.andExpect(jsonPath("$.data.invoiceDate").value(nullValue())).andExpect(jsonPath("$.data.updatedAt").value(nullValue()))
			.andExpect(jsonPath("$.data.updatedBy").value(nullValue())).andExpect(jsonPath("$.data.progress").value(nullValue()))
			.andExpect(jsonPath("$.data.purchaseOrders[*].code", contains("PO-T-0005", "PO-T-0006")))
			.andExpect(jsonPath("$.data.purchaseOrders[0].orderedAt").value("2026-04-12T17:00:00Z"))
			.andExpect(jsonPath("$.data.purchaseOrders[0].responsible.employeeId").value(2))
			.andExpect(jsonPath("$.data.purchaseOrders[0].responsible.code").value("NV-T-02"))
			.andExpect(jsonPath("$.data.purchaseOrders[0].responsible.fullName").value("Trần Thị Bình"))
			.andExpect(jsonPath("$.data.purchaseOrders[0].responsible.avatarUrl").value("/avatars/nv-t-02.png"))
			.andExpect(jsonPath("$.data.purchaseOrders[1].responsible.avatarUrl").value(nullValue()))
			.andExpect(jsonPath("$.data.documents", empty())).andExpect(jsonPath("$.data.payments", empty()));
		var open = tree(openPeriod(ACTIVE, "admin"));
		for (String key : List.of("id", "closedAt", "closedBy", "dueDate", "daysUntilDue", "invoiceDate", "updatedAt", "updatedBy",
			"progress")) {
			assertThat(open.has(key)).as(key).isTrue();
		}
	}

	@Test
	void openPeriodOffersCloseOnlyToActorsWithClosePermission() throws Exception {
		for (var actor : Map.of("admin", List.of("close"), "closer", List.of("close"), "payer", List.<String>of(), "viewer",
			List.<String>of()).entrySet()) {
			assertThat(strings(tree(openPeriod(ACTIVE, actor.getKey())).get("availableActions"))).as(actor.getKey())
				.isEqualTo(actor.getValue());
		}
	}

	@Test
	void supplierThatNeverOrderedHasNoOpenPeriod() throws Exception {
		openPeriod(NEVER_ORDERED, "viewer").andExpect(status().isOk()).andExpect(content().string("{\"isSuccess\":true,\"data\":null}"));
		clock.setDate(LocalDate.of(2026, 5, 2));
		openPeriod(NEVER_ORDERED, "admin").andExpect(content().string("{\"isSuccess\":true,\"data\":null}"));
	}

	@Test
	void supplierClosedThroughTodayHasNoOpenPeriodUntilTheNextDay() throws Exception {
		openPeriod(CLOSED_TODAY, "admin").andExpect(status().isOk()).andExpect(content().string("{\"isSuccess\":true,\"data\":null}"));

		clock.setDate(LocalDate.of(2026, 4, 16));
		read(openPeriod(CLOSED_TODAY, "admin")).andExpect(jsonPath("$.data.status").value("open"))
			.andExpect(jsonPath("$.data.startDate").value("2026-04-16")).andExpect(jsonPath("$.data.endDate").value("2026-04-16"))
			.andExpect(jsonPath("$.data.purchaseOrderCount").value(0)).andExpect(jsonPath("$.data.totalAmount").value(0))
			.andExpect(jsonPath("$.data.dueState").value("none")).andExpect(jsonPath("$.data.availableActions", empty()))
			.andExpect(jsonPath("$.data.version").value(1));
	}

	@Test
	void openPeriodWithoutOrdersHasZeroTotalsAndNoActions() throws Exception {
		for (String actor : List.of("admin", "closer", "payer", "viewer")) {
			read(openPeriod(EMPTY_OPEN, actor)).andExpect(jsonPath("$.data.id").value(nullValue()))
				.andExpect(jsonPath("$.data.status").value("open")).andExpect(jsonPath("$.data.isTentative").value(true))
				.andExpect(jsonPath("$.data.month").value("2026-04")).andExpect(jsonPath("$.data.startDate").value("2026-04-11"))
				.andExpect(jsonPath("$.data.endDate").value("2026-04-15")).andExpect(jsonPath("$.data.totalAmount").value(0))
				.andExpect(jsonPath("$.data.paidAmount").value(0)).andExpect(jsonPath("$.data.remainingAmount").value(0))
				.andExpect(jsonPath("$.data.purchaseOrderCount").value(0)).andExpect(jsonPath("$.data.dueState").value("none"))
				.andExpect(jsonPath("$.data.dueDate").value(nullValue())).andExpect(jsonPath("$.data.version").value(2))
				.andExpect(jsonPath("$.data.paymentTermBasis").value("monthEnd")).andExpect(jsonPath("$.data.paymentTermDays").value(15))
				.andExpect(jsonPath("$.data.availableActions", empty())).andExpect(jsonPath("$.data.purchaseOrders", empty()))
				.andExpect(jsonPath("$.data.progress").value(nullValue()));
		}
	}

	@Test
	void openPeriodChecksSupplierFlowAndActor() throws Exception {
		error(mvc.perform(get(P + "/suppliers/999/open-period")), 404, "Postpaid.SupplierNotFound");
		error(openPeriod(PREPAID, "admin"), 404, "Postpaid.SupplierNotFound");
		error(mvc.perform(get(P + "/suppliers/" + ACTIVE + "/open-period").param("flow", "external-supply")), 400,
			"Postpaid.FlowNotSupported").andExpect(jsonPath("$.fieldErrors.flow[0].code").value("Postpaid.FlowNotSupported"));
		error(mvc.perform(get(P + "/suppliers/" + ACTIVE + "/open-period").param("flow", "fuel")), 400, "Postpaid.FlowInvalid");
		error(mvc.perform(get(P + "/suppliers/" + ACTIVE + "/open-period").header(ACTOR_HEADER, "ghost")), 403,
			"AuthZ.PermissionMissing");
		read(mvc.perform(get(P + "/suppliers/" + ACTIVE + "/open-period"))).andExpect(jsonPath("$.data.status").value("open"));
	}

	@Test
	void closedPeriodCarriesHeaderTermsAndNullableActors() throws Exception {
		read(period(LATEST_PERIOD, "admin")).andExpect(jsonPath("$.data.id").value(LATEST_PERIOD))
			.andExpect(jsonPath("$.data.supplierId").value(ACTIVE)).andExpect(jsonPath("$.data.flow").value("purchase"))
			.andExpect(jsonPath("$.data.month").value("2026-04")).andExpect(jsonPath("$.data.status").value("unpaid"))
			.andExpect(jsonPath("$.data.isTentative").value(false)).andExpect(jsonPath("$.data.startDate").value("2026-03-20"))
			.andExpect(jsonPath("$.data.endDate").value("2026-04-12")).andExpect(jsonPath("$.data.closedAt").value("2026-04-12T10:15:00Z"))
			.andExpect(jsonPath("$.data.closedBy").value(CLOSER_REF)).andExpect(jsonPath("$.data.totalAmount").value(7_000_000))
			.andExpect(jsonPath("$.data.paidAmount").value(0)).andExpect(jsonPath("$.data.remainingAmount").value(7_000_000))
			.andExpect(jsonPath("$.data.dueDate").value("2026-05-05")).andExpect(jsonPath("$.data.dueState").value("normal"))
			.andExpect(jsonPath("$.data.daysUntilDue").value(20)).andExpect(jsonPath("$.data.purchaseOrderCount").value(1))
			.andExpect(jsonPath("$.data.version").value(1)).andExpect(jsonPath("$.data.paymentTermBasis").value("monthEnd"))
			.andExpect(jsonPath("$.data.paymentTermDays").value(5)).andExpect(jsonPath("$.data.invoiceDate").value(nullValue()))
			.andExpect(jsonPath("$.data.updatedAt").value(nullValue())).andExpect(jsonPath("$.data.updatedBy").value(nullValue()))
			.andExpect(jsonPath("$.data.progress").value(nullValue())).andExpect(jsonPath("$.data.payments", empty()))
			.andExpect(jsonPath("$.data.documents", empty()))
			.andExpect(jsonPath("$.data.availableActions", contains("updateClosing", "recordPayment", "viewActivity")));
		var latest = tree(period(LATEST_PERIOD, "viewer"));
		assertThat(latest.has("updatedBy")).isTrue();
		assertThat(latest.has("invoiceDate")).isTrue();
		assertThat(strings(latest.get("availableActions"))).containsExactly("viewActivity");
		assertThat(strings(tree(period(LATEST_PERIOD, "closer")).get("availableActions"))).containsExactly("updateClosing", "viewActivity");
		assertThat(strings(tree(period(LATEST_PERIOD, "payer")).get("availableActions"))).containsExactly("recordPayment", "viewActivity");

		read(period(OVERDUE_PERIOD, "admin")).andExpect(jsonPath("$.data.status").value("overdue"))
			.andExpect(jsonPath("$.data.month").value("2026-03")).andExpect(jsonPath("$.data.dueDate").value("2026-03-29"))
			.andExpect(jsonPath("$.data.dueState").value("overdue")).andExpect(jsonPath("$.data.daysUntilDue").value(-17))
			.andExpect(jsonPath("$.data.paidAmount").value(8_000_000)).andExpect(jsonPath("$.data.remainingAmount").value(12_000_000))
			.andExpect(jsonPath("$.data.version").value(3)).andExpect(jsonPath("$.data.updatedBy").value(ADMIN_REF))
			.andExpect(jsonPath("$.data.progress.paidAmount").value(8_000_000))
			.andExpect(jsonPath("$.data.progress.remainingAmount").value(12_000_000))
			.andExpect(jsonPath("$.data.progress.paidPercent").value(40)).andExpect(jsonPath("$.data.progress.remainingPercent").value(60))
			.andExpect(jsonPath("$.data.progress.isOverdue").value(true))
			.andExpect(jsonPath("$.data.availableActions", contains("recordPayment", "updatePayment", "viewActivity")));
		var overdue = tree(period(OVERDUE_PERIOD, "admin"));
		assertThat(Instant.parse(overdue.get("updatedAt").asString())).isEqualTo(Instant.parse("2026-03-20T01:00:00.5Z"));
		assertThat(overdue.get("updatedAt").asString()).endsWith("Z");
	}

	@Test
	void closedPeriodListsOrdersDocumentsAndPaymentsInContractOrder() throws Exception {
		read(period(OVERDUE_PERIOD, "admin")).andExpect(jsonPath("$.data.purchaseOrders[*].id", contains(33, 32, 31)))
			.andExpect(jsonPath("$.data.purchaseOrders[*].code", contains("PO-T-0002", "PO-T-0001", "PO-T-0003")))
			.andExpect(jsonPath("$.data.purchaseOrders[*].orderedAt",
				contains("2026-03-02T09:30:00Z", "2026-03-05T02:00:00Z", "2026-03-05T02:00:00Z")))
			.andExpect(jsonPath("$.data.purchaseOrderCount").value(3)).andExpect(jsonPath("$.data.totalAmount").value(20_000_000))
			.andExpect(jsonPath("$.data.documents[*].id", contains(42, 41, 43))).andExpect(jsonPath("$.data.documentCount").value(3))
			.andExpect(jsonPath("$.data.documents[2].fileName").value("Bảng kê 3.png"))
			.andExpect(jsonPath("$.data.documents[2].contentType").value("image/png"))
			.andExpect(jsonPath("$.data.documents[2].size").value(4))
			.andExpect(jsonPath("$.data.documents[2].uploadedBy").value(CLOSER_REF))
			.andExpect(jsonPath("$.data.documents[2].uploadedAt").value("2026-03-19T09:00:00Z"))
			.andExpect(jsonPath("$.data.documents[2].downloadUrl").value("/api/fuel-management/v1/postpaid-payments/documents/43/content"))
			.andExpect(jsonPath("$.data.payments[*].no", contains(2, 1))).andExpect(jsonPath("$.data.paymentCount").value(2))
			.andExpect(jsonPath("$.data.payments[0].id").value(52)).andExpect(jsonPath("$.data.payments[0].type").value("partial"))
			.andExpect(jsonPath("$.data.payments[0].amount").value(3_000_000))
			.andExpect(jsonPath("$.data.payments[0].paidAt").value("2026-04-01T03:00:00Z"))
			.andExpect(jsonPath("$.data.payments[0].recordedBy").value(ADMIN_REF))
			.andExpect(jsonPath("$.data.payments[0].updatedBy").value(nullValue()))
			.andExpect(jsonPath("$.data.payments[0].updatedAt").value(nullValue()))
			.andExpect(jsonPath("$.data.payments[0].availableActions", contains("updatePayment")))
			.andExpect(jsonPath("$.data.payments[1].paidAt").value("2026-03-25T01:30:00Z"))
			.andExpect(jsonPath("$.data.payments[1].recordedBy").value(PAYER_REF))
			.andExpect(jsonPath("$.data.payments[1].updatedBy").value(ADMIN_REF))
			.andExpect(jsonPath("$.data.payments[1].updatedAt").value("2026-03-26T03:00:00Z"))
			.andExpect(jsonPath("$.data.payments[1].availableActions", empty()));
		var payments = tree(period(OVERDUE_PERIOD, "admin")).get("payments");
		assertThat(Instant.parse(payments.get(1).get("recordedAt").asString())).isEqualTo(Instant.parse("2026-03-25T02:00:00.123456Z"));
		assertThat(payments.get(0).has("updatedBy")).isTrue();
		read(period(OVERDUE_PERIOD, "closer")).andExpect(jsonPath("$.data.payments[0].availableActions", empty()))
			.andExpect(jsonPath("$.data.availableActions", contains("viewActivity")));
	}

	@Test
	void activityHistoryOnlyListsThePeriodNewestFirstThenIdDescending() throws Exception {
		read(history(OVERDUE_PERIOD, "viewer")).andExpect(jsonPath("$.data[*].id", contains(65, 63, 62, 66, 61)))
			.andExpect(jsonPath("$.data[*].action", contains("recordPayment", "updatePayment", "recordPayment", "updateClosing", "close")))
			.andExpect(jsonPath("$.data[0].content").value("Đã ghi nhận thanh toán 3,000,000 đ — Lần 2"))
			.andExpect(jsonPath("$.data[0].actor").value(ADMIN_REF))
			.andExpect(jsonPath("$.data[0].occurredAt").value("2026-04-01T03:00:00Z"))
			.andExpect(jsonPath("$.data[0].metadata.startDate").value("2026-03-01"))
			.andExpect(jsonPath("$.data[0].metadata.endDate").value("2026-03-19"))
			.andExpect(jsonPath("$.data[0].metadata.paymentNo").value(2)).andExpect(jsonPath("$.data[0].metadata.amount").value(3_000_000))
			.andExpect(jsonPath("$.data[2].actor").value(PAYER_REF))
			.andExpect(jsonPath("$.data[4].content").value("Đã chốt công nợ kỳ 01/03 – 19/03"))
			.andExpect(jsonPath("$.data[4].actor").value(CLOSER_REF));
		var history = tree(history(OVERDUE_PERIOD, "admin"));
		assertThat(Instant.parse(history.get(1).get("occurredAt").asString())).isEqualTo(Instant.parse("2026-03-25T02:00:00.123456Z"))
			.isEqualTo(Instant.parse(history.get(2).get("occurredAt").asString()));
		assertThat(history.get(4).get("metadata").has("paymentNo")).isFalse();
		assertThat(history.get(4).get("metadata").has("amount")).isFalse();
		for (var entry : history) {
			assertThat(entry.get("occurredAt").asString()).endsWith("Z");
			assertThat(entry.get("content").asString()).doesNotContain("[", "]");
		}

		read(history(LATEST_PERIOD, "admin")).andExpect(jsonPath("$.data[*].id", contains(64)));
		read(history(TODAY_PERIOD, "admin")).andExpect(jsonPath("$.data", empty()));
	}

	@Test
	void unknownPeriodsAreNotFoundAndEveryActorCanView() throws Exception {
		error(period(999_999, "admin"), 404, "Postpaid.PeriodNotFound").andExpect(jsonPath("$.errorType").value("NotFound"))
			.andExpect(jsonPath("$.message").value("Không tìm thấy kỳ chốt công nợ."));
		error(history(999_999, "viewer"), 404, "Postpaid.PeriodNotFound");
		error(mvc.perform(get(P + "/periods/abc")), 400, "Validation.Failed");
		error(mvc.perform(get(P + "/periods/abc/activity-history")), 400, "Validation.Failed");
		error(period(OVERDUE_PERIOD, "ghost"), 403, "AuthZ.PermissionMissing");
		error(history(OVERDUE_PERIOD, "ghost"), 403, "AuthZ.PermissionMissing");
		for (String actor : List.of("admin", "closer", "payer", "viewer")) {
			read(period(OVERDUE_PERIOD, actor)).andExpect(jsonPath("$.data.id").value(OVERDUE_PERIOD));
			read(history(OVERDUE_PERIOD, actor)).andExpect(jsonPath("$.data[0].id").value(65));
			read(openPeriod(ACTIVE, actor)).andExpect(jsonPath("$.data.status").value("open"));
		}
	}

	private ResultActions openPeriod(long supplierId, String actor) throws Exception {
		return mvc.perform(get(P + "/suppliers/" + supplierId + "/open-period").param("flow", "purchase").header(ACTOR_HEADER, actor));
	}

	private ResultActions period(long periodId, String actor) throws Exception {
		return mvc.perform(get(P + "/periods/" + periodId).header(ACTOR_HEADER, actor));
	}

	private ResultActions history(long periodId, String actor) throws Exception {
		return mvc.perform(get(P + "/periods/" + periodId + "/activity-history").header(ACTOR_HEADER, actor));
	}

	private static ResultActions read(ResultActions result) throws Exception {
		return result.andExpect(status().isOk()).andExpect(jsonPath("$.isSuccess").value(true));
	}

	private static ResultActions error(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.statusCode").value(status)).andExpect(jsonPath("$.errorCode").value(code));
	}

	private JsonNode tree(ResultActions result) throws Exception {
		var body = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		return json.readTree(body).get("data");
	}

	private static List<String> strings(JsonNode array) {
		return array.valueStream().map(JsonNode::asString).toList();
	}

	private void supplier(long id, String method, String basis, int days, int ledgerVersion) {
		jdbc.update("""
			INSERT INTO postpaid_supplier (id, code, name, branch_code, supplier_type, payment_method, payment_term_basis,
			    payment_term_days, ledger_version)
			VALUES (?, ?, ?, 'DEMO', 'purchase', ?, ?, ?, ?)
			""", id, "NCC-PT-" + id, "Nhà cung cấp kiểm thử " + id, method, basis, days, ledgerVersion);
	}

	private void period(long id, long supplierId, String start, String end, long total, String due, String basis, int days,
		String closedAt, Long updatedBy, String updatedAt, int version) {
		jdbc.update("""
			INSERT INTO postpaid_period (id, supplier_id, flow, start_date, end_date, period_month, total_amount, due_date,
			    payment_term_basis, payment_term_days, closed_by, closed_at, updated_by, updated_at, version)
			VALUES (?, ?, 'purchase', ?, ?, ?, ?, ?, ?, ?, 2, ?, ?, ?, ?)
			""", id, supplierId, LocalDate.parse(start), LocalDate.parse(end), end.substring(0, 7), total, LocalDate.parse(due), basis,
			days, utc(closedAt), updatedBy, utc(updatedAt), version);
	}

	private void order(long id, long supplierId, String code, String orderedAt, long responsibleId, long amount, Long periodId) {
		jdbc.update("""
			INSERT INTO postpaid_purchase_order (id, supplier_id, code, ordered_at, responsible_id, amount, period_id)
			VALUES (?, ?, ?, ?, ?, ?, ?)
			""", id, supplierId, code, utc(orderedAt), responsibleId, amount, periodId);
	}

	private void document(long id, long periodId, String fileName, String contentType, String uploadedAt) {
		jdbc.update("""
			INSERT INTO postpaid_document (id, owner_id, period_id, file_name, content_type, file_size, content_bytes, uploaded_at)
			VALUES (?, 2, ?, ?, ?, 4, ?, ?)
			""", id, periodId, fileName, contentType, new byte[] {1, 2, 3, 4}, utc(uploadedAt));
	}

	private void payment(long id, int no, long amount, String paidAt, long recordedBy, String recordedAt, Long updatedBy,
		String updatedAt) {
		jdbc.update("""
			INSERT INTO postpaid_payment (id, period_id, payment_no, payment_type, amount, paid_at, recorded_by, recorded_at,
			    updated_by, updated_at)
			VALUES (?, ?, ?, 'partial', ?, ?, ?, ?, ?, ?)
			""", id, OVERDUE_PERIOD, no, amount, utc(paidAt), recordedBy, utc(recordedAt), updatedBy, utc(updatedAt));
	}

	private void activity(long id, long periodId, String action, String content, long actorId, String occurredAt, Integer paymentNo,
		Long amount) {
		var range = jdbc.queryForMap("SELECT start_date, end_date FROM postpaid_period WHERE id = ?", periodId);
		jdbc.update("""
			INSERT INTO postpaid_activity (id, period_id, action_name, content, actor_id, occurred_at, start_date, end_date,
			    payment_no, amount)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", id, periodId, action, content, actorId, utc(occurredAt), range.get("start_date"), range.get("end_date"), paymentNo,
			amount);
	}

	private static LocalDateTime utc(String instant) {
		return instant == null ? null : LocalDateTime.ofInstant(Instant.parse(instant), ZoneOffset.UTC);
	}
}
