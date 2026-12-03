package com.orca.backend.features.fuelstation;

import static com.orca.backend.features.fuelstation.FuelStationApiContract.ACTOR_HEADER;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.REQUESTS;
import static com.orca.backend.features.fuelstation.FuelStationApiContract.STATIONS;
import static com.orca.backend.features.fuelstation.controller.FuelStationResponseFactory.XLSX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.Set;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.orca.backend.features.fuelstation.exception.FuelStationException;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository;
import com.orca.backend.features.fuelstation.repository.FuelDocumentRepository.NewDocument;
import com.orca.backend.features.fuelstation.repository.FuelStationListRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRepository.StationSnapshot;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository;
import com.orca.backend.features.fuelstation.repository.FuelStationRequestRepository.RequestState;
import com.orca.backend.features.fuelstation.service.FuelRequestPolicy;
import com.orca.backend.features.fuelstation.service.FuelStationActorResolver;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FuelListApiTest {

	private static final Instant DAY_START = Instant.parse("2026-04-10T00:00:00Z");
	private static final Instant DAY_END = Instant.parse("2026-04-10T23:59:59.999999Z");
	private static final Instant NEXT_DAY = Instant.parse("2026-04-11T00:00:00Z");

	@Autowired
	private MockMvc mvc;
	@Autowired
	private FuelStationActorResolver identity;
	@Autowired
	private FuelStationRequestRepository requests;
	@Autowired
	private FuelStationRepository stations;
	@Autowired
	private FuelDocumentRepository documents;
	@Autowired
	private FuelStationListRepository listReader;
	@Autowired
	private JdbcTemplate jdbc;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		String mysqlUrl = System.getenv("ORCA_FUEL_TEST_MYSQL_URL");
		registry.add("spring.datasource.url", () -> mysqlUrl == null
			? "jdbc:h2:mem:orca_fuel_list_test;MODE=MySQL" : mysqlUrl);
		registry.add("spring.datasource.username", () -> mysqlUrl == null ? "sa" : "root");
		registry.add("spring.datasource.password", () -> "");
	}

	@Test
	void officialPagingAndFiltersUseTheSameProjectionAsExcel() throws Exception {
		long image = documents.insert(new NewDocument("admin", FuelDocumentRepository.IMAGE, "image.png", "image/png",
			new byte[] {1, 2, 3}, "image-hash", null, DAY_START, NEXT_DAY));
		long first = station("Cây dầu 100%", "Hà Đông", "inactive", "IGAS-DEMO-001", 1, image, DAY_START);
		long second = station("Cây dầu khác", "Hà Nội", "inactive", "IGAS-DEMO-002", 2, null, DAY_START);
		long third = station("Trạm đang chạy", "Đà Nẵng", "active", "OTHER-SENSOR", 3, null, NEXT_DAY);

		mvc.perform(get(STATIONS).header(ACTOR_HEADER, "viewer").param("page", "2").param("pageSize", "1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isSuccess").value(true))
			.andExpect(jsonPath("$.data.items[0].id").value((int) second))
			.andExpect(jsonPath("$.data.items[0].imageUrl").value(nullValue()))
			.andExpect(jsonPath("$.data.totalCount").value(3))
			.andExpect(jsonPath("$.data.page").value(2));
		mvc.perform(get(STATIONS).param("pageSize", "1000"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.pageSize").value(100))
			.andExpect(jsonPath("$.data.items[*].id", contains((int) third, (int) second, (int) first)));
		mvc.perform(get(STATIONS).param("search", "100%").param("status", "inactive").param("representativeId", "1")
			.param("address", "HÀ ĐÔNG").param("currentFuelLiters", "0").param("totalCapacityLiters", "5000.500")
			.param("minimumPumpThresholdLiters", "250").param("poTriggerLiters", "800"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.totalCount").value(1))
			.andExpect(jsonPath("$.data.items[0].id").value((int) first))
			.andExpect(jsonPath("$.data.items[0].representativeCode").value("NV-DEMO-001"))
			.andExpect(jsonPath("$.data.items[0].imageUrl").value(STATIONS + "/documents/" + image))
			.andExpect(jsonPath("$.data.items[0].createdAtUtc").value("2026-04-10T00:00:00Z"));
		mvc.perform(get(STATIONS).param("search", "%"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.totalCount").value(1));
		mvc.perform(get(STATIONS).param("currentFuelLiters", "0.000001"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.totalCount").value(0));

		byte[] bytes = mvc.perform(post(STATIONS + "/exports").header(ACTOR_HEADER, "viewer")
			.contentType(MediaType.APPLICATION_JSON).content("""
				{"status":"inactive","currentFuelLiters":0,"totalCapacityLiters":5000.5,"page":2,"pageSize":1}
				"""))
			.andExpect(status().isOk()).andExpect(content().contentType(XLSX))
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"cay-dau-noi-bo.xlsx\""))
			.andReturn().getResponse().getContentAsByteArray();
		try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
			var sheet = workbook.getSheetAt(0);
			assertThat(sheet.getLastRowNum()).isEqualTo(2);
			assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("Cây dầu khác");
			assertThat(sheet.getRow(2).getCell(1).getStringCellValue()).isEqualTo("Cây dầu 100%");
			assertThat(sheet.getRow(2).getCell(7).getNumericCellValue()).isEqualTo(5000.5);
			assertThat(sheet.getRow(2).getCell(10).getCellType()).isEqualTo(CellType.NUMERIC);
		}
	}

	@Test
	void requestsRespectDraftPrivacyDateBoundariesAndUnfilteredPendingCount() throws Exception {
		long pending = request("creator", "pendingApproval", "Chờ duyệt", DAY_END);
		long pendingNextDay = request("admin", "pendingApproval", "Chờ duyệt mai", NEXT_DAY);
		long draft = request("2", "draft", "Bản nháp riêng", DAY_START);
		long confirmed = request("creator", "confirmed", "Đã xác nhận", DAY_START);
		long rejected = request("creator", "rejected", "Đã từ chối", DAY_START);
		var changed = new RequestState("rejected", 2, "Đã từ chối", "{}", null, null, null, null, null, null);
		assertThat(requests.update(rejected, 1, changed, NEXT_DAY.plusSeconds(1))).isTrue();

		mvc.perform(get(REQUESTS).header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.totalCount").value(4))
			.andExpect(jsonPath("$.data.items[0].id").value((int) rejected))
			.andExpect(jsonPath("$.data.items[*].id", hasItem((int) draft)))
			.andExpect(jsonPath("$.data.items[*].id", not(hasItem((int) confirmed))));
		mvc.perform(get(REQUESTS).header(ACTOR_HEADER, "approver").param("includeApproved", "true"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.totalCount").value(4))
			.andExpect(jsonPath("$.data.items[*].id", not(hasItem((int) draft))))
			.andExpect(jsonPath("$.data.items[*].id", hasItem((int) confirmed)));
		mvc.perform(get(REQUESTS).param("status", "confirmed"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].id").value((int) confirmed))
			.andExpect(jsonPath("$.data.pendingCount").value(2));
		mvc.perform(get(REQUESTS).header(ACTOR_HEADER, "creator").param("createdById", "2")
			.param("createdFrom", "2026-04-10").param("createdTo", "2026-04-10")
			.param("search", FuelRequestPolicy.requestCode(pending)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].id").value((int) pending))
			.andExpect(jsonPath("$.data.items[0].businessRequestId").value((int) pending))
			.andExpect(jsonPath("$.data.items[0].createdById").value(2))
			.andExpect(jsonPath("$.data.items[0].createdByUsername").value("creator"))
			.andExpect(jsonPath("$.data.items[0].workflowState").value("pendingApproval"))
			.andExpect(jsonPath("$.data.items[0].availableActions", contains("revoke")))
			.andExpect(jsonPath("$.data.items[0].detailUrl").value(REQUESTS + "/" + pending))
			.andExpect(jsonPath("$.data.pendingCount").value(2));
		mvc.perform(get(REQUESTS).header(ACTOR_HEADER, "approver").param("createdTo", "2026-04-10")
			.param("status", "pendingApproval"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.items[*].id", contains((int) pending)))
			.andExpect(jsonPath("$.data.items[0].availableActions", contains("approve", "reject")));
		assertThat(listReader.findPendingRequestTargets(identity.resolve("approver"), null, Set.of(pendingNextDay), 10))
			.containsExactly(pending);

		byte[] bytes = mvc.perform(post(REQUESTS + "/exports").header(ACTOR_HEADER, "approver")
			.contentType(MediaType.APPLICATION_JSON).content("""
				{"createdById":2,"createdTo":"2026-04-10","status":"pendingApproval"}
				"""))
			.andExpect(status().isOk()).andExpect(content().contentType(XLSX))
			.andReturn().getResponse().getContentAsByteArray();
		try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
			var sheet = workbook.getSheetAt(0);
			assertThat(sheet.getLastRowNum()).isEqualTo(1);
			assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo(FuelRequestPolicy.requestCode(pending));
		}
	}

	@Test
	void excelCapsMatchingRowsAtFiveThousand() throws Exception {
		jdbc.batchUpdate("""
			INSERT INTO fuel_station_request (owner_id, status, version, name, proposal_json, created_at, updated_at)
			VALUES ('admin', 'pendingApproval', 1, 'Export cap', '{}', '2026-04-10 00:00:00', '2026-04-10 00:00:00')
			""", Collections.nCopies(5001, new Object[0]));
		byte[] bytes = mvc.perform(post(REQUESTS + "/exports").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
		try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
			assertThat(workbook.getSheetAt(0).getLastRowNum()).isEqualTo(5000);
		}
	}

	@Test
	void lookupsPermissionsAndValidationUseTheFuelEnvelope() throws Exception {
		station("Hà Đông", "Hà Nội", "inactive", "IGAS-DEMO-001", 1, null, DAY_START);
		mvc.perform(get(STATIONS + "/lookups").header(ACTOR_HEADER, "creator"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data.actor.id").value(2))
			.andExpect(jsonPath("$.data.permissions.create").value(true))
			.andExpect(jsonPath("$.data.permissions.approve").value(false));
		mvc.perform(get(STATIONS + "/sensors/igas/options"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.data[*].sensorExternalId", contains(
				"IGAS-DEMO-002", "IGAS-DEMO-OFFLINE", "IGAS-DEMO-NO-READING")));
		mvc.perform(get(REQUESTS).header(ACTOR_HEADER, "viewer"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing"));
		mvc.perform(post(REQUESTS + "/exports").header(ACTOR_HEADER, "viewer").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("AuthZ.PermissionMissing"));
		mvc.perform(get(STATIONS).header(ACTOR_HEADER, "unknown"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.isSuccess").value(false));
		mvc.perform(get(REQUESTS).param("createdFrom", "10/04/2026"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.createdFrom[0].code").value("Validation.Failed"));
		mvc.perform(get(REQUESTS).param("page", "0"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.page[0].code").value("Validation.Failed"));
		mvc.perform(post(STATIONS + "/exports").contentType(MediaType.APPLICATION_JSON).content("{"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("Validation.Failed"));
		assertThatThrownBy(() -> new FuelStationActorResolver(false).resolve("admin")).isInstanceOf(FuelStationException.class)
			.hasMessage("The local fuel station module is disabled.");
	}

	@Test
	void sharedStoresKeepDocumentMetadataRevisionsAndVersionGuards() {
		long image = documents.insert(new NewDocument("creator", FuelDocumentRepository.IMAGE, "ảnh.png", "image/png",
			new byte[] {1, 2, 3}, "hash", null, DAY_START, NEXT_DAY));
		assertThat(documents.findMetadata(image).orElseThrow().size()).isEqualTo(3);
		assertThat(documents.readContent(image).orElseThrow()).containsExactly(1, 2, 3);
		assertThat(documents.findUsage(image).referenced()).isFalse();
		long id = request("creator", "draft", "Nháp", DAY_START);
		assertThat(requests.lockById(id).orElseThrow().state().version()).isEqualTo(1);
		var revision = requests.appendRevision(id, "{}", "hash", DAY_START);
		var next = requests.appendRevision(id, "{}", "different", DAY_END);
		assertThat(next.no()).isEqualTo(2);
		assertThat(requests.findRevision(id, revision.id()).orElseThrow().revision()).isEqualTo(revision);
		var state = new RequestState("pendingApproval", 2, "Nháp", "{}", image, null, next.id(), next.revisionHash(), null, null);
		assertThat(requests.update(id, 1, state, DAY_END)).isTrue();
		assertThat(requests.update(id, 1, state, DAY_END)).isFalse();
		assertThat(requests.delete(id, 1)).isFalse();
		requests.appendActivity(id, "creator", "submit", "pendingApproval", null, DAY_END);
		assertThat(requests.findActivities(id)).singleElement().satisfies(activity -> {
			assertThat(activity.action()).isEqualTo("submit");
			assertThat(activity.occurredAt()).isEqualTo(DAY_END);
		});
		assertThat(documents.findUsage(image).requests()).singleElement()
			.satisfies(reference -> assertThat(reference.ownerId()).isEqualTo("creator"));
	}

	private long request(String owner, String status, String name, Instant createdAt) {
		return requests.insert(owner, new RequestState(status, 1, name, "{}", null, null, null, null, null, null), createdAt);
	}

	private long station(String name, String address, String status, String sensor, long representative, Long imageFileId,
		Instant now) {
		long source = request("admin", "confirmed", name, now);
		return stations.insert(new StationSnapshot(source, stations.nextCode(), status, name, address, representative,
			imageFileId, sensor, new BigDecimal("5000.5"), BigDecimal.ZERO, new BigDecimal("250"), new BigDecimal("800"), "{}"),
			now);
	}
}
