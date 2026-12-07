package com.orca.backend.features.postpaid;

import static com.orca.backend.features.postpaid.PostpaidApiContract.ACTOR_HEADER;
import static com.orca.backend.features.postpaid.PostpaidApiContract.DEMO_RESET;
import static com.orca.backend.features.postpaid.PostpaidApiContract.LOOKUPS;
import static com.orca.backend.features.postpaid.PostpaidApiContract.SUPPLIERS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.orca.backend.features.postpaid.dto.PaymentTermBasis;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository;
import com.orca.backend.features.postpaid.repository.PostpaidSupplierRepository.SupplierRecord;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Lookups, overview, month periods and export of BE-1: A2–A7, A9, A14, B1, E1, E9, D21, D22, K10, K11, K12. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostpaidTestClock.Config.class)
@TestPropertySource(properties = "orca.postpaid.demo.reset-enabled=true")
class PostpaidOverviewApiTest {

	private static final LocalDate T = PostpaidTestClock.today(PostpaidTestClock.DEFAULT_INSTANT);
	private static final String MONEY = "#,##0";
	private static final List<String> HEADER = List.of("Tháng", "Trạng thái tháng", "Kỳ", "Trạng thái kỳ", "Ngày chốt",
		"Hạn thanh toán", "Số PO", "Tổng công nợ", "Đã thanh toán", "Còn lại");
	private static final Map<String, String> MONTH_LABELS = Map.of("noTransaction", "Không giao dịch", "overdue", "Quá hạn",
		"inProgress", "Đang diễn ra", "completed", "Hoàn tất");
	private static final Map<String, String> PERIOD_LABELS = Map.of("open", "Chưa chốt", "settled", "Đã tất toán", "overdue",
		"Quá hạn", "partiallyPaid", "Thanh toán một phần", "unpaid", "Chưa thanh toán");
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	@Autowired
	private MockMvc mvc;
	@Autowired
	private PostpaidTestClock clock;
	@Autowired
	private PostpaidSupplierRepository suppliers;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private JsonMapper json;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		PostpaidTestDatabase.register(registry, "orca_postpaid_overview_test");
	}

	@BeforeEach
	void resetDemo() throws Exception {
		clock.reset();
		mvc.perform(post(DEMO_RESET)).andExpect(status().isOk());
	}

	@Test
	void lookupsGiveTheActorPermissionsAndBusinessClock() throws Exception {
		mvc.perform(get(LOOKUPS).param("flow", "purchase").header(ACTOR_HEADER, "viewer")).andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true)).andExpect(jsonPath("$.data.branchCode").value("DEMO"))
			.andExpect(jsonPath("$.data.flow").value("purchase")).andExpect(jsonPath("$.data.actor.id").value(4))
			.andExpect(jsonPath("$.data.actor.username").value("viewer")).andExpect(jsonPath("$.data.actor.fullName").value("Người xem"))
			.andExpect(jsonPath("$.data.permissions.view").value(true)).andExpect(jsonPath("$.data.permissions.close").value(false))
			.andExpect(jsonPath("$.data.permissions.pay").value(false)).andExpect(jsonPath("$.data.today").value("2026-04-15"))
			.andExpect(jsonPath("$.data.now").value("2026-04-15T03:00:00Z")).andExpect(jsonPath("$.data.dueSoonDays").value(7))
			.andExpect(jsonPath("$.data.depositThresholdPercent").value(95))
			.andExpect(jsonPath("$.data.upload.allowedExtensions", contains("pdf", "jpg", "jpeg", "png", "xml")))
			.andExpect(jsonPath("$.data.upload.maxFileSizeBytes").value(10_485_760));
		mvc.perform(get(LOOKUPS).header(ACTOR_HEADER, "closer")).andExpect(jsonPath("$.data.flow").value("purchase"))
			.andExpect(jsonPath("$.data.permissions.close").value(true)).andExpect(jsonPath("$.data.permissions.pay").value(false));

		clock.set(Instant.parse("2026-04-30T17:30:00Z"));
		mvc.perform(get(LOOKUPS)).andExpect(jsonPath("$.data.today").value("2026-05-01"))
			.andExpect(jsonPath("$.data.now").value("2026-04-30T17:30:00Z"));
	}

	@Test
	void everyRouteChecksActorBeforeFlow() throws Exception {
		List<String> routes = List.of(LOOKUPS, SUPPLIERS, SUPPLIERS + "/1/years", SUPPLIERS + "/1/overview",
			SUPPLIERS + "/1/months/2026-04/periods");
		for (String route : routes) {
			fieldError(mvc.perform(get(route).param("flow", "external-supply")), 400, "Postpaid.FlowNotSupported", "flow");
			fieldError(mvc.perform(get(route).param("flow", "fuel")), 400, "Postpaid.FlowInvalid", "flow");
			mvc.perform(get(route).param("flow", "fuel").header(ACTOR_HEADER, "ghost")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing"));
			mvc.perform(get(route).header(ACTOR_HEADER, "viewer")).andExpect(status().isOk());
		}
	}

	@Test
	void suppliersListPostpaidPurchaseSuppliersInVietnameseOrder() throws Exception {
		mvc.perform(get(SUPPLIERS).param("flow", "purchase").header(ACTOR_HEADER, "viewer")).andExpect(status().isOk())
			.andExpect(jsonPath("$.data[*].id", contains(1, 2, 3, 4)))
			.andExpect(jsonPath("$.data[*].name", contains("Petrolimex Cầu Giấy", "PV Oil Hà Nội", "Xăng dầu Long Biên", "Xăng dầu Mipec")))
			.andExpect(jsonPath("$.data[0].code").value("NCC-TS-01")).andExpect(jsonPath("$.data[0].hasDeposit").value(false))
			.andExpect(jsonPath("$.data[0].depositAmount").value(nullValue()))
			.andExpect(jsonPath("$.data[0].paymentTermBasis").value("closingDate"))
			.andExpect(jsonPath("$.data[0].paymentTermDays").value(15))
			.andExpect(jsonPath("$.data[1].hasDeposit").value(true)).andExpect(jsonPath("$.data[1].depositAmount").value(100_000_000))
			.andExpect(jsonPath("$.data[1].paymentTermBasis").value("monthEnd")).andExpect(jsonPath("$.data[1].paymentTermDays").value(10))
			.andExpect(jsonPath("$.data[2].depositAmount").value(200_000_000))
			.andExpect(jsonPath("$.data[2].paymentTermBasis").value("invoiceDate"))
			.andExpect(jsonPath("$.data[2].paymentTermDays").value(7))
			.andExpect(jsonPath("$.data[3].paymentTermDays").value(30));
	}

	@Test
	void supplierSearchIgnoresCaseDiacriticsAndSurroundingSpaces() throws Exception {
		insertSupplier(100, "NCC-DA-01", "Đông Anh Petro");
		Map<String, List<Integer>> cases = new LinkedHashMap<>();
		cases.put("cau giay", List.of(1));
		cases.put("PETROLIMEX CẦU", List.of(1));
		cases.put("ncc-ts-03", List.of(3));
		cases.put("  XANG DAU ", List.of(3, 4));
		cases.put("petro", List.of(100, 1));
		cases.put("dong anh", List.of(100));
		cases.put("ĐÔNG", List.of(100));
		cases.put("Sóc Sơn", List.of());
		cases.put("Trả trước", List.of());
		cases.put("", List.of(100, 1, 2, 3, 4));
		cases.put("   ", List.of(100, 1, 2, 3, 4));
		for (var entry : cases.entrySet()) {
			var data = data(mvc.perform(get(SUPPLIERS).param("search", entry.getKey()).header(ACTOR_HEADER, "viewer")));
			List<Integer> ids = new ArrayList<>();
			for (int index = 0; index < data.size(); index++) {
				ids.add(data.get(index).get("id").asInt());
			}
			assertThat(ids).as(entry.getKey()).isEqualTo(entry.getValue());
		}
	}

	@Test
	void suppliersTieOnCodeAndStopAtFifty() throws Exception {
		insertSupplier(100, "NCC-TS-00", "xang dau mipec");
		mvc.perform(get(SUPPLIERS).param("search", "mipec")).andExpect(jsonPath("$.data[*].id", contains(100, 4)));
		for (int index = 0; index < 60; index++) {
			insertSupplier(200 + index, "NCC-AP-%02d".formatted(index), "An Phát %02d".formatted(index));
		}
		var data = data(mvc.perform(get(SUPPLIERS)));
		assertThat(data.size()).isEqualTo(50);
		for (int index = 0; index < 50; index++) {
			assertThat(data.get(index).get("name").asString()).isEqualTo("An Phát %02d".formatted(index));
		}
		mvc.perform(get(SUPPLIERS).param("search", "mipec")).andExpect(jsonPath("$.data[*].id", contains(100, 4)));
	}

	@Test
	void yearsRunFromTheCurrentYearBackToTheFirstPurchaseOrder() throws Exception {
		mvc.perform(get(SUPPLIERS + "/1/years").header(ACTOR_HEADER, "viewer")).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.years", contains(2026, 2025))).andExpect(jsonPath("$.data.defaultYear").value(2026));
		mvc.perform(get(SUPPLIERS + "/4/years")).andExpect(jsonPath("$.data.years", contains(2026)))
			.andExpect(jsonPath("$.data.defaultYear").value(2026));
		clock.setDate(LocalDate.of(2028, 1, 5));
		mvc.perform(get(SUPPLIERS + "/1/years")).andExpect(jsonPath("$.data.years", contains(2028, 2027, 2026, 2025)))
			.andExpect(jsonPath("$.data.defaultYear").value(2028));
		mvc.perform(get(SUPPLIERS + "/4/years")).andExpect(jsonPath("$.data.years", contains(2028)));
		for (String id : List.of("5", "6", "999")) {
			notFound(mvc.perform(get(SUPPLIERS + "/" + id + "/years")));
		}
	}

	@Test
	void branchASumsClosedPeriodsOfTheSelectedYear() throws Exception {
		mvc.perform(get(SUPPLIERS + "/1/overview").header(ACTOR_HEADER, "viewer")).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.flow").value("purchase")).andExpect(jsonPath("$.data.year").value(2026))
			.andExpect(jsonPath("$.data.today").value("2026-04-15")).andExpect(jsonPath("$.data.supplier.id").value(1))
			.andExpect(jsonPath("$.data.supplier.code").value("NCC-TS-01")).andExpect(jsonPath("$.data.deposit").value(nullValue()))
			.andExpect(jsonPath("$.data.summary.totalDebtAmount").value(180_000_000))
			.andExpect(jsonPath("$.data.summary.paidAmount").value(75_000_000))
			.andExpect(jsonPath("$.data.summary.remainingAmount").value(105_000_000));
		mvc.perform(get(SUPPLIERS + "/1/overview").param("year", "2025")).andExpect(jsonPath("$.data.year").value(2025))
			.andExpect(jsonPath("$.data.summary.totalDebtAmount").value(40_000_000))
			.andExpect(jsonPath("$.data.summary.paidAmount").value(40_000_000))
			.andExpect(jsonPath("$.data.summary.remainingAmount").value(0));
		mvc.perform(get(SUPPLIERS + "/1/overview").param("year", "2024")).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.summary.totalDebtAmount").value(0)).andExpect(jsonPath("$.data.months", hasSize(12)))
			.andExpect(jsonPath("$.data.months[*].status", contains(repeat("noTransaction", 12))))
			.andExpect(jsonPath("$.data.months[*].periodCount", contains(repeat(0, 12))));
		assertThat(data(mvc.perform(get(SUPPLIERS + "/1/overview").param("flow", "purchase").param("year", "2026"))))
			.isEqualTo(data(mvc.perform(get(SUPPLIERS + "/1/overview"))));
	}

	@Test
	void depositBlockCoversEveryYearWhileTheYearFiltersSummaryAndMonths() throws Exception {
		var current = data(mvc.perform(get(SUPPLIERS + "/2/overview").header(ACTOR_HEADER, "viewer")));
		var deposit = current.get("deposit");
		assertThat(deposit.get("depositAmount").asLong()).isEqualTo(100_000_000);
		assertThat(deposit.get("usedAmount").asLong()).isEqualTo(105_000_000);
		assertThat(deposit.get("remainingAmount").asLong()).isZero();
		assertThat(deposit.get("exceededAmount").asLong()).isEqualTo(5_000_000);
		assertThat(deposit.get("usedPercent").asInt()).isEqualTo(105);
		assertThat(deposit.get("remainingPercent").asInt()).isZero();
		assertThat(deposit.get("exceededPercent").asInt()).isEqualTo(5);
		assertThat(deposit.get("thresholdPercent").asInt()).isEqualTo(95);
		assertThat(deposit.get("level").asString()).isEqualTo("exceeded");
		assertThat(deposit.get("overduePeriodCount").asInt()).isEqualTo(2);
		assertThat(current.get("summary").get("totalDebtAmount").asLong()).isEqualTo(185_000_000);
		assertThat(current.get("summary").get("paidAmount").asLong()).isEqualTo(80_000_000);
		assertThat(current.get("summary").get("remainingAmount").asLong()).isEqualTo(105_000_000);

		for (String year : List.of("2025", "2020")) {
			var other = data(mvc.perform(get(SUPPLIERS + "/2/overview").param("year", year)));
			assertThat(other.get("deposit")).as(year).isEqualTo(deposit);
			assertThat(other.get("summary").get("totalDebtAmount").asLong()).isZero();
			assertThat(other.get("months").size()).isEqualTo(12);
			for (int index = 0; index < 12; index++) {
				assertThat(other.get("months").get(index).get("status").asString()).isEqualTo("noTransaction");
				assertThat(other.get("months").get(index).get("periodCount").asInt()).isZero();
			}
		}

		mvc.perform(get(SUPPLIERS + "/3/overview")).andExpect(jsonPath("$.data.deposit.usedAmount").value(50_000_000))
			.andExpect(jsonPath("$.data.deposit.remainingAmount").value(150_000_000))
			.andExpect(jsonPath("$.data.deposit.usedPercent").value(25)).andExpect(jsonPath("$.data.deposit.remainingPercent").value(75))
			.andExpect(jsonPath("$.data.deposit.exceededAmount").value(0)).andExpect(jsonPath("$.data.deposit.level").value("normal"))
			.andExpect(jsonPath("$.data.deposit.overduePeriodCount").value(0));
	}

	@Test
	void depositLevelUsesTheUnroundedRatio() throws Exception {
		Map<Long, List<Object>> cases = new LinkedHashMap<>();
		cases.put(52_631_579L, List.of(95, "normal", 2_631_579L, 0L));
		cases.put(52_000_000L, List.of(96, "warning", 2_000_000L, 0L));
		cases.put(50_000_000L, List.of(100, "warning", 0L, 0L));
		cases.put(49_999_999L, List.of(100, "exceeded", 0L, 1L));
		for (var entry : cases.entrySet()) {
			jdbc.update("UPDATE postpaid_supplier SET deposit_amount = ? WHERE id = 3", entry.getKey());
			var deposit = data(mvc.perform(get(SUPPLIERS + "/3/overview"))).get("deposit");
			assertThat(deposit.get("usedPercent").asInt()).as("%d", entry.getKey()).isEqualTo(entry.getValue().get(0));
			assertThat(deposit.get("level").asString()).as("%d", entry.getKey()).isEqualTo(entry.getValue().get(1));
			assertThat(deposit.get("remainingAmount").asLong()).as("%d", entry.getKey()).isEqualTo(entry.getValue().get(2));
			assertThat(deposit.get("exceededAmount").asLong()).as("%d", entry.getKey()).isEqualTo(entry.getValue().get(3));
		}
	}

	@Test
	void monthsRunNewestFirstUpToTheCurrentMonth() throws Exception {
		mvc.perform(get(SUPPLIERS + "/1/overview"))
			.andExpect(jsonPath("$.data.months[*].month", contains("2026-04", "2026-03", "2026-02", "2026-01")))
			.andExpect(jsonPath("$.data.months[*].year", contains(2026, 2026, 2026, 2026)))
			.andExpect(jsonPath("$.data.months[*].monthNumber", contains(4, 3, 2, 1)))
			.andExpect(jsonPath("$.data.months[*].status", contains("inProgress", "overdue", "completed", "noTransaction")))
			.andExpect(jsonPath("$.data.months[*].totalAmount", contains(90_000_000, 75_000_000, 30_000_000, 0)))
			.andExpect(jsonPath("$.data.months[*].periodCount", contains(3, 2, 1, 0)))
			.andExpect(jsonPath("$.data.months[*].isCurrentMonth", contains(true, false, false, false)));
		var months = data(mvc.perform(get(SUPPLIERS + "/1/overview").param("year", "2025"))).get("months");
		assertThat(months.size()).isEqualTo(12);
		for (int index = 0; index < 12; index++) {
			var month = months.get(index);
			assertThat(month.get("month").asString()).isEqualTo(YearMonth.of(2025, 12 - index).toString());
			assertThat(month.get("isCurrentMonth").asBoolean()).isFalse();
			assertThat(month.get("status").asString()).isEqualTo(index == 9 ? "completed" : "noTransaction");
			assertThat(month.get("totalAmount").asLong()).isEqualTo(index == 9 ? 40_000_000 : 0);
		}
		mvc.perform(get(SUPPLIERS + "/4/overview")).andExpect(jsonPath("$.data.months[*].status", contains(repeat("noTransaction", 4))))
			.andExpect(jsonPath("$.data.months[*].totalAmount", contains(repeat(0, 4))));
	}

	@Test
	void monthPeriodsSortByStartDateWithTheOpenPeriodLast() throws Exception {
		var overviewMonths = data(mvc.perform(get(SUPPLIERS + "/1/overview"))).get("months");
		var april = data(
			mvc.perform(get(SUPPLIERS + "/1/months/2026-04/periods").param("flow", "purchase").header(ACTOR_HEADER, "viewer")));
		assertThat(april.get("month")).isEqualTo(overviewMonths.get(0));
		var periods = april.get("periods");
		assertThat(periods.size()).isEqualTo(3);
		assertThat(List.of(periods.get(0).get("startDate").asString(), periods.get(1).get("startDate").asString())).isSorted();
		assertThat(periods.get(0).get("endDate").asString()).isEqualTo(T.minusDays(12).toString());
		assertThat(periods.get(1).get("endDate").asString()).isEqualTo(T.minusDays(3).toString());
		assertThat(periods.get(0).get("status").asString()).isEqualTo("partiallyPaid");
		assertThat(periods.get(1).get("availableActions").get(0).asString()).isEqualTo("viewActivity");
		var open = periods.get(2);
		assertThat(open.get("id").isNull()).isTrue();
		assertThat(open.get("status").asString()).isEqualTo("open");
		assertThat(open.get("isTentative").asBoolean()).isTrue();
		assertThat(open.get("month").asString()).isEqualTo("2026-04");
		assertThat(open.get("closedBy").isNull()).isTrue();
		assertThat(open.get("dueDate").isNull()).isTrue();
		assertThat(open.get("dueState").asString()).isEqualTo("none");
		assertThat(open.get("totalAmount").asLong()).isEqualTo(15_000_000);
		assertThat(open.get("availableActions").size()).isZero();
		long total = 0;
		for (int index = 0; index < periods.size(); index++) {
			total += periods.get(index).get("totalAmount").asLong();
		}
		assertThat(april.get("month").get("totalAmount").asLong()).isEqualTo(total);
		mvc.perform(get(SUPPLIERS + "/1/months/2026-04/periods").header(ACTOR_HEADER, "closer"))
			.andExpect(jsonPath("$.data.periods[2].availableActions", contains("close")))
			.andExpect(jsonPath("$.data.periods[1].availableActions", contains("updateClosing", "viewActivity")));

		for (int index = 1; index < overviewMonths.size(); index++) {
			var month = overviewMonths.get(index);
			var detail = data(mvc.perform(get(SUPPLIERS + "/1/months/" + month.get("month").asString() + "/periods")));
			assertThat(detail.get("month")).isEqualTo(month);
			assertThat(detail.get("periods").size()).isEqualTo(month.get("periodCount").asInt());
			for (int period = 0; period < detail.get("periods").size(); period++) {
				assertThat(detail.get("periods").get(period).get("isTentative").asBoolean()).isFalse();
			}
		}
		mvc.perform(get(SUPPLIERS + "/1/months/2025-03/periods")).andExpect(jsonPath("$.data.month.status").value("completed"))
			.andExpect(jsonPath("$.data.periods[*].status", contains("settled")));
		mvc.perform(get(SUPPLIERS + "/1/months/2019-07/periods")).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.month.status").value("noTransaction")).andExpect(jsonPath("$.data.periods", hasSize(0)));
		mvc.perform(get(SUPPLIERS + "/4/months/2026-04/periods")).andExpect(jsonPath("$.data.month.periodCount").value(0))
			.andExpect(jsonPath("$.data.periods", hasSize(0)));
	}

	@Test
	void openPeriodWithoutOrdersIsCountedButAddsNothing() throws Exception {
		jdbc.update("DELETE FROM postpaid_purchase_order WHERE supplier_id = 1 AND period_id IS NULL");
		mvc.perform(get(SUPPLIERS + "/1/overview")).andExpect(jsonPath("$.data.months[0].periodCount").value(3))
			.andExpect(jsonPath("$.data.months[0].totalAmount").value(75_000_000))
			.andExpect(jsonPath("$.data.months[0].status").value("inProgress"));
		mvc.perform(get(SUPPLIERS + "/1/months/2026-04/periods")).andExpect(jsonPath("$.data.periods", hasSize(3)))
			.andExpect(jsonPath("$.data.periods[2].status").value("open"))
			.andExpect(jsonPath("$.data.periods[2].purchaseOrderCount").value(0))
			.andExpect(jsonPath("$.data.periods[2].totalAmount").value(0))
			.andExpect(jsonPath("$.data.periods[2].availableActions", hasSize(0)));

		settle(T.minusDays(12), 3, 25_000_000);
		settle(T.minusDays(3), 1, 25_000_000);
		mvc.perform(get(SUPPLIERS + "/1/months/2026-04/periods")).andExpect(jsonPath("$.data.month.periodCount").value(3))
			.andExpect(jsonPath("$.data.month.totalAmount").value(75_000_000))
			.andExpect(jsonPath("$.data.month.status").value("completed"))
			.andExpect(jsonPath("$.data.periods[*].status", contains("settled", "settled", "open")));
	}

	@Test
	void invalidYearMonthAndSupplierAreRejected() throws Exception {
		fieldError(mvc.perform(get(SUPPLIERS + "/1/overview").param("year", "2027")), 400, "Postpaid.YearInvalid", "year")
			.andExpect(jsonPath("$.message").value("Năm không hợp lệ."));
		fieldError(mvc.perform(get(SUPPLIERS + "/1/overview").param("year", "0")), 400, "Postpaid.YearInvalid", "year");
		fieldError(mvc.perform(get(SUPPLIERS + "/1/overview").param("year", "abc")), 400, "Validation.Failed", "year");
		for (String month : List.of("2026-13", "2026-4", "2026-05", "2027-01", "2026-00", "abcd", "2026-04-01")) {
			fieldError(mvc.perform(get(SUPPLIERS + "/1/months/" + month + "/periods")), 400, "Postpaid.MonthInvalid", "month")
				.andExpect(jsonPath("$.message").value("Tháng không hợp lệ."));
		}
		for (String id : List.of("5", "6", "999")) {
			notFound(mvc.perform(get(SUPPLIERS + "/" + id + "/overview")));
			notFound(mvc.perform(get(SUPPLIERS + "/" + id + "/months/2026-04/periods")));
			notFound(exportRequest(Long.parseLong(id), "{\"year\":2026}"));
		}
		clock.setDate(LocalDate.of(2026, 5, 1));
		mvc.perform(get(SUPPLIERS + "/1/months/2026-05/periods")).andExpect(status().isOk())
			.andExpect(jsonPath("$.data.month.isCurrentMonth").value(true));
		mvc.perform(get(SUPPLIERS + "/1/overview")).andExpect(jsonPath("$.data.months[0].month").value("2026-05"));
	}

	@Test
	void exportMatchesTheOverviewOfEveryYear() throws Exception {
		for (int year : List.of(2026, 2025, 2024)) {
			var response = exportRequest(1, "{\"flow\":\"purchase\",\"year\":" + year + "}", "viewer").andExpect(status().isOk())
				.andExpect(content().contentType(PostpaidApiContract.XLSX_CONTENT_TYPE))
				.andExpect(header().string("Content-Disposition", "attachment; filename=\"cong-no-tra-sau-NCC-TS-01-" + year
					+ ".xlsx\"; filename*=UTF-8''cong-no-tra-sau-NCC-TS-01-" + year + ".xlsx"))
				.andReturn().getResponse();
			try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
				assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
				Sheet sheet = workbook.getSheetAt(0);
				assertThat(sheet.getSheetName()).isEqualTo("Công nợ trả sau");
				var head = head(sheet);
				assertText(head.get("Nhà cung cấp"), "Petrolimex Cầu Giấy");
				assertText(head.get("Luồng"), "Mua dầu");
				assertText(head.get("Năm"), String.valueOf(year));
				assertText(head.get("Thời điểm xuất"), "15/04/2026 10:00");
				var overview = data(mvc.perform(get(SUPPLIERS + "/1/overview").param("year", String.valueOf(year))));
				assertMoney(head.get("Tổng công nợ"), overview.get("summary").get("totalDebtAmount").asLong());
				assertMoney(head.get("Đã thanh toán"), overview.get("summary").get("paidAmount").asLong());
				assertMoney(head.get("Còn phải trả"), overview.get("summary").get("remainingAmount").asLong());
				assertThat(head).doesNotContainKey("Tổng cọc");
				assertRowsFollowTheOverview(sheet, 1, overview);
			}
		}
	}

	@Test
	void exportWritesClosingDatesInVietnamTime() throws Exception {
		jdbc.update("UPDATE postpaid_period SET closed_at = '2026-04-12 18:30:00' WHERE supplier_id = 1 AND end_date = ?",
			T.minusDays(3));
		var sheet = sheet(exportRequest(1, "{\"year\":2026}"));
		var rows = tableRows(sheet);
		var latest = rows.get(1);
		assertText(latest.getCell(2), "04/04 - 12/04");
		assertText(latest.getCell(4), "13/04/2026");
		assertText(latest.getCell(5), T.minusDays(3).plusDays(15).format(DATE));
		var open = rows.get(2);
		assertText(open.getCell(2), "13/04 - 15/04 (tạm tính)");
		assertText(open.getCell(3), "Chưa chốt");
		assertThat(blank(open.getCell(4)) && blank(open.getCell(5)) && blank(open.getCell(8)) && blank(open.getCell(9))).isTrue();
		assertThat(open.getCell(6).getNumericCellValue()).isEqualTo(3);
		assertMoney(open.getCell(7), 15_000_000);
		var january = rows.get(rows.size() - 1);
		assertText(january.getCell(0), "Tháng 01/2026");
		assertText(january.getCell(1), "Không giao dịch");
		assertText(january.getCell(2), "—");
		for (int column = 3; column < HEADER.size(); column++) {
			assertThat(blank(january.getCell(column))).isTrue();
		}
	}

	@Test
	void exportOfAnOpenPeriodWithoutOrdersKeepsTheZeroTotal() throws Exception {
		jdbc.update("DELETE FROM postpaid_purchase_order WHERE supplier_id = 1 AND period_id IS NULL");
		var open = tableRows(sheet(exportRequest(1, "{\"year\":2026}"))).get(2);
		assertText(open.getCell(2), "13/04 - 15/04 (tạm tính)");
		assertThat(open.getCell(6).getNumericCellValue()).isZero();
		assertMoney(open.getCell(7), 0);
		assertThat(blank(open.getCell(8)) && blank(open.getCell(9))).isTrue();
	}

	@Test
	void branchBExportCarriesTheDepositBlockOfEveryYear() throws Exception {
		var overview = data(mvc.perform(get(SUPPLIERS + "/2/overview")));
		for (int year : List.of(2026, 2025)) {
			var sheet = sheet(exportRequest(2, "{\"year\":" + year + "}", "viewer"));
			var head = head(sheet);
			assertText(head.get("Nhà cung cấp"), "PV Oil Hà Nội");
			assertMoney(head.get("Tổng cọc"), 100_000_000);
			assertMoney(head.get("Đã dùng"), 105_000_000);
			assertMoney(head.get("Còn lại"), 0);
			assertMoney(head.get("Quá"), 5_000_000);
			assertThat(head.get("Tỷ lệ đã dùng (%)").getNumericCellValue()).isEqualTo(105);
			assertThat(head.get("Số kỳ quá hạn").getNumericCellValue()).isEqualTo(2);
			assertThat(head).doesNotContainKeys("Tổng công nợ", "Còn phải trả");
			assertRowsFollowTheOverview(sheet, 2, year == 2026 ? overview
				: data(mvc.perform(get(SUPPLIERS + "/2/overview").param("year", String.valueOf(year)))));
		}
	}

	@Test
	void exportErrorsKeepTheJsonEnvelope() throws Exception {
		fieldError(exportRequest(1, "{}"), 400, "Validation.Failed", "year");
		mvc.perform(post(SUPPLIERS + "/1/exports").contentType(MediaType.APPLICATION_JSON).content("{"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("Validation.Failed"));
		fieldError(exportRequest(1, "{\"year\":2027}"), 400, "Postpaid.YearInvalid", "year")
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
		fieldError(exportRequest(1, "{\"flow\":\"external-supply\",\"year\":2026}"), 400, "Postpaid.FlowNotSupported", "flow");
		fieldError(exportRequest(1, "{\"flow\":\"fuel\",\"year\":2026}"), 400, "Postpaid.FlowInvalid", "flow");
		exportRequest(1, "{\"year\":2026}", "ghost").andExpect(status().isForbidden())
			.andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing"));
		for (String actor : List.of("admin", "closer", "payer", "viewer")) {
			exportRequest(4, "{\"year\":2026}", actor).andExpect(status().isOk());
		}
	}

	private void assertRowsFollowTheOverview(Sheet sheet, long supplierId, JsonNode overview) throws Exception {
		var rows = tableRows(sheet);
		var months = overview.get("months");
		int index = 0;
		for (int monthIndex = 0; monthIndex < months.size(); monthIndex++) {
			var month = months.get(monthIndex);
			String label = "Tháng " + month.get("month").asString().substring(5) + "/" + month.get("month").asString().substring(0, 4);
			var periods = data(mvc.perform(get(SUPPLIERS + "/" + supplierId + "/months/" + month.get("month").asString() + "/periods")))
				.get("periods");
			if (periods.isEmpty()) {
				var row = rows.get(index++);
				assertText(row.getCell(0), label);
				assertText(row.getCell(1), MONTH_LABELS.get(month.get("status").asString()));
				assertText(row.getCell(2), "—");
				for (int column = 3; column < HEADER.size(); column++) {
					assertThat(blank(row.getCell(column))).as(label).isTrue();
				}
				continue;
			}
			for (int periodIndex = 0; periodIndex < periods.size(); periodIndex++) {
				var period = periods.get(periodIndex);
				var row = rows.get(index++);
				boolean open = period.get("isTentative").asBoolean();
				String range = dayMonth(period.get("startDate")) + " - " + dayMonth(period.get("endDate"));
				assertText(row.getCell(0), label);
				assertText(row.getCell(1), MONTH_LABELS.get(month.get("status").asString()));
				assertText(row.getCell(2), open ? range + " (tạm tính)" : range);
				assertText(row.getCell(3), PERIOD_LABELS.get(period.get("status").asString()));
				assertThat(row.getCell(6).getCellType()).isEqualTo(CellType.NUMERIC);
				assertThat((long) row.getCell(6).getNumericCellValue()).isEqualTo(period.get("purchaseOrderCount").asLong());
				assertMoney(row.getCell(7), period.get("totalAmount").asLong());
				if (open) {
					assertThat(blank(row.getCell(4)) && blank(row.getCell(5)) && blank(row.getCell(8)) && blank(row.getCell(9))).isTrue();
				} else {
					assertText(row.getCell(4), PostpaidTestClock.today(Instant.parse(period.get("closedAt").asString())).format(DATE));
					assertText(row.getCell(5), LocalDate.parse(period.get("dueDate").asString()).format(DATE));
					assertMoney(row.getCell(8), period.get("paidAmount").asLong());
					assertMoney(row.getCell(9), period.get("remainingAmount").asLong());
				}
			}
		}
		assertThat(rows).hasSize(index);
	}

	private static String dayMonth(JsonNode date) {
		return LocalDate.parse(date.asString()).format(DateTimeFormatter.ofPattern("dd/MM"));
	}

	/** Label in column A to value in column B for every row above the table header. */
	private static Map<String, Cell> head(Sheet sheet) {
		Map<String, Cell> head = new LinkedHashMap<>();
		for (Row row : sheet) {
			if (isHeader(row)) {
				return head;
			}
			if (row.getCell(0) != null) {
				head.put(row.getCell(0).getStringCellValue(), row.getCell(1));
			}
		}
		throw new AssertionError("table header row is missing");
	}

	private static List<Row> tableRows(Sheet sheet) {
		List<Row> rows = new ArrayList<>();
		boolean table = false;
		for (Row row : sheet) {
			if (table) {
				rows.add(row);
			}
			table |= isHeader(row);
		}
		assertThat(table).as("table header row").isTrue();
		return rows;
	}

	private static boolean isHeader(Row row) {
		for (int column = 0; column < HEADER.size(); column++) {
			var cell = row.getCell(column);
			if (cell == null || cell.getCellType() != CellType.STRING || !HEADER.get(column).equals(cell.getStringCellValue())) {
				return false;
			}
		}
		return true;
	}

	private Sheet sheet(ResultActions result) throws Exception {
		byte[] bytes = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
		return new XSSFWorkbook(new ByteArrayInputStream(bytes)).getSheetAt(0);
	}

	private static void assertText(Cell cell, String expected) {
		assertThat(cell).as("cell for %s", expected).isNotNull();
		assertThat(cell.getCellType()).as(expected).isEqualTo(CellType.STRING);
		assertThat(cell.getStringCellValue()).isEqualTo(expected);
	}

	private static void assertMoney(Cell cell, long expected) {
		assertThat(cell).as("cell for %d", expected).isNotNull();
		assertThat(cell.getCellType()).isEqualTo(CellType.NUMERIC);
		assertThat((long) cell.getNumericCellValue()).isEqualTo(expected);
		assertThat(cell.getCellStyle().getDataFormatString()).isEqualTo(MONEY);
	}

	private static boolean blank(Cell cell) {
		return cell == null || cell.getCellType() == CellType.BLANK;
	}

	private ResultActions exportRequest(long supplierId, String body) throws Exception {
		return exportRequest(supplierId, body, null);
	}

	private ResultActions exportRequest(long supplierId, String body, String actor) throws Exception {
		MockHttpServletRequestBuilder request = post(SUPPLIERS + "/" + supplierId + "/exports").contentType(MediaType.APPLICATION_JSON)
			.content(body.getBytes(StandardCharsets.UTF_8));
		return mvc.perform(actor == null ? request : request.header(ACTOR_HEADER, actor));
	}

	private void settle(LocalDate endDate, int paymentNo, long amount) {
		jdbc.update("""
			INSERT INTO postpaid_payment (period_id, payment_no, payment_type, amount, paid_at, recorded_by, recorded_at)
			SELECT id, ?, 'partial', ?, '2026-04-15 02:00:00', 3, '2026-04-15 02:00:00' FROM postpaid_period
			WHERE supplier_id = 1 AND end_date = ?
			""", paymentNo, amount, endDate);
	}

	private void insertSupplier(long id, String code, String name) {
		suppliers.insert(new SupplierRecord(id, code, name, "DEMO", PostpaidSupplierRepository.TYPE_PURCHASE,
			PostpaidSupplierRepository.METHOD_POSTPAID, null, PaymentTermBasis.CLOSING_DATE, 15, 1));
	}

	private JsonNode data(ResultActions result) throws Exception {
		String body = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		return json.readTree(body).get("data");
	}

	private static Object[] repeat(Object value, int count) {
		Object[] values = new Object[count];
		Arrays.fill(values, value);
		return values;
	}

	private static ResultActions notFound(ResultActions result) throws Exception {
		return result.andExpect(status().isNotFound()).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.errorCode").value("Postpaid.SupplierNotFound")).andExpect(jsonPath("$.errorType").value("NotFound"));
	}

	private static ResultActions fieldError(ResultActions result, int status, String code, String field) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.statusCode").value(status)).andExpect(jsonPath("$.errorCode").value(code))
			.andExpect(jsonPath("$.fieldErrors." + field + "[0].code").value(code));
	}
}
